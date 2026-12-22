/* global chrome */
// Atualização de preços em lote: abre cada produto numa aba em segundo plano, lê o preço com o mesmo
// leitor do painel (page/collect.js) e registra no Grupromo (POST /offers/{id}/price).
import { api } from '../lib/api.js';
import { detectStore, formatPrice, sourceOf, toApiPrice } from '../lib/core.js';

const $ = (id) => document.getElementById(id);
const params = new URLSearchParams(location.search);
const AUTO = params.get('auto') === '1';
const ALARM = 'grupix-price-check';
const LOCK_MAX_MS = 3 * 60 * 60 * 1000;

let stopRequested = false;
let workerTab = null;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const money = (v) => (v ? `R$ ${formatPrice(Number(v))}` : '—');

// ---------- Opções ----------

function options() {
  return {
    hours: Number($('hours').value),
    limit: Math.min(200, Math.max(1, Number($('limit').value) || 50)),
    interval: Math.min(120, Math.max(3, Number($('interval').value) || 8)),
    deactivate: $('deactivate').checked,
  };
}

async function loadOptions() {
  const { priceRunOptions: o, priceAuto: a } = await chrome.storage.local.get(['priceRunOptions', 'priceAuto']);
  if (o) {
    $('hours').value = String(o.hours);
    $('limit').value = o.limit;
    $('interval').value = o.interval;
    $('deactivate').checked = o.deactivate;
  }
  $('auto').checked = Boolean(a?.enabled);
  if (a?.time) $('auto-time').value = a.time;
  const alarm = await chrome.alarms.get(ALARM);
  $('auto-status').textContent = alarm
    ? `Próxima conferência automática: ${new Date(alarm.scheduledTime).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })}.`
    : 'Conferência automática desligada.';
}

/** Próxima ocorrência do horário (hoje, se ainda não passou; senão amanhã). */
function nextAt(time) {
  const [h, m] = time.split(':').map(Number);
  const d = new Date();
  d.setHours(h, m, 0, 0);
  if (d.getTime() <= Date.now() + 60_000) d.setDate(d.getDate() + 1);
  return d.getTime();
}

$('save-auto').addEventListener('click', async () => {
  const enabled = $('auto').checked;
  const time = $('auto-time').value || '08:00';
  await chrome.storage.local.set({ priceAuto: { enabled, time }, priceRunOptions: options() });
  await chrome.alarms.clear(ALARM);
  if (enabled) chrome.alarms.create(ALARM, { when: nextAt(time), periodInMinutes: 24 * 60 });
  await loadOptions();
});

// ---------- Aba de trabalho ----------

/** Navega a aba de trabalho até a página e espera carregar (com limite de tempo). */
async function open(url) {
  if (workerTab) {
    try {
      await chrome.tabs.get(workerTab);
    } catch {
      workerTab = null; // o usuário fechou a aba
    }
  }
  let sawLoading = false;
  const loaded = new Promise((resolve) => {
    const timer = setTimeout(done, 45_000);
    function done() {
      clearTimeout(timer);
      chrome.tabs.onUpdated.removeListener(listener);
      resolve();
    }
    function listener(tabId, info) {
      if (tabId !== workerTab) return;
      if (info.status === 'loading') sawLoading = true;
      if (info.status === 'complete' && sawLoading) done();
    }
    chrome.tabs.onUpdated.addListener(listener);
  });
  if (workerTab) {
    await chrome.tabs.update(workerTab, { url });
  } else {
    const tab = await chrome.tabs.create({ url, active: false });
    workerTab = tab.id;
    sawLoading = true;
  }
  await loaded;
  await sleep(2500); // preço carregado por JavaScript (Mercado Livre, Shopee)
}

/** Lê o produto na aba; tenta de novo enquanto a página termina de carregar. */
async function read() {
  let last = 'Não consegui ler a página.';
  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      await chrome.scripting.executeScript({ target: { tabId: workerTab }, files: ['page/collect.js'] });
      const [{ result }] = await chrome.scripting.executeScript({
        target: { tabId: workerTab },
        func: () => {
          try {
            return { data: globalThis.grupixCollect() };
          } catch (error) {
            return { error: error.message };
          }
        },
      });
      if (result?.data) return result.data;
      last = result?.error || last;
      if (/verificação/i.test(last)) return { captcha: true, error: last };
    } catch {
      last = 'A página não pôde ser lida (ela pode ter sido fechada ou redirecionada).';
    }
    await sleep(2000);
  }
  return { error: last };
}

// ---------- Execução ----------

function addRow(offer, before, now, result, kind) {
  $('results').hidden = false;
  const tr = document.createElement('tr');
  tr.className = kind;
  const name = document.createElement('td');
  const link = document.createElement('a');
  link.href = offer.sourceUrl;
  link.target = '_blank';
  link.rel = 'noopener';
  link.textContent = offer.title;
  name.append(link);
  const cells = [before, now, result].map((text, i) => {
    const td = document.createElement('td');
    td.textContent = text;
    if (i < 2) td.className = 'num';
    return td;
  });
  tr.append(name, ...cells);
  $('rows').append(tr);
}

async function lock() {
  const { priceRunActive } = await chrome.storage.local.get('priceRunActive');
  if (priceRunActive && Date.now() - priceRunActive < LOCK_MAX_MS) return false;
  await chrome.storage.local.set({ priceRunActive: Date.now() });
  return true;
}

async function run() {
  const opts = options();
  await chrome.storage.local.set({ priceRunOptions: opts });
  $('error').textContent = '';
  $('rows').replaceChildren();
  $('results').hidden = true;
  if (!(await lock())) {
    $('error').textContent = 'Já existe uma atualização de preços em andamento (em outra aba).';
    return;
  }
  stopRequested = false;
  $('start').hidden = true;
  $('stop').hidden = false;
  const totals = { checked: 0, changed: 0, deactivated: 0, failed: 0 };
  let stoppedReason = '';
  try {
    $('status').textContent = 'Buscando as ofertas para conferir…';
    const offers = await api(`/api/v1/offers/price-check?olderThanHours=${opts.hours}&limit=${opts.limit}`);
    if (!offers.length) {
      $('status').textContent = 'Nenhuma oferta para conferir agora: todas estão com o preço em dia.';
      return;
    }
    for (const [i, offer] of offers.entries()) {
      if (stopRequested) {
        stoppedReason = 'interrompida por você';
        break;
      }
      $('status').textContent = `Conferindo ${i + 1} de ${offers.length}: ${offer.title}`;
      const store = detectStore(offer.sourceUrl);
      if (!store) {
        totals.failed++;
        addRow(offer, money(offer.promoPrice), '—', 'Página do produto inválida.', 'fail');
        continue;
      }
      await open(offer.sourceUrl);
      const data = await read();
      if (data.captcha) {
        totals.failed++;
        addRow(offer, money(offer.promoPrice), '—', data.error, 'fail');
        stoppedReason = 'a loja pediu uma verificação (captcha)';
        if (!AUTO && workerTab) await chrome.tabs.update(workerTab, { active: true });
        $('error').textContent = AUTO
          ? 'A loja pediu uma verificação. A conferência parou; rode de novo mais tarde.'
          : 'A loja pediu uma verificação. Resolva na aba que abriu e clique em Iniciar de novo.';
        if (!AUTO) workerTab = null; // deixa a aba aberta para o usuário
        break;
      }
      if (data.error) {
        totals.failed++;
        addRow(offer, money(offer.promoPrice), '—', data.error, 'fail');
        continue;
      }
      // A loja pode redirecionar para outro anúncio: só atualiza se for o mesmo produto.
      const opened = sourceOf(store, data.pageUrl);
      const id = offer.sourceKey.split(':').pop().replace(/^MLB/, '');
      if (opened?.key !== offer.sourceKey && !data.pageUrl.includes(id)) {
        totals.failed++;
        addRow(offer, money(offer.promoPrice), '—', 'A loja abriu outro produto (o anúncio pode ter acabado). Confira manualmente.', 'fail');
        continue;
      }
      try {
        if (data.unavailable) {
          if (!opts.deactivate) {
            totals.checked++;
            addRow(offer, money(offer.promoPrice), 'esgotado', 'Esgotado na loja (mantida ativa).', 'off');
            continue;
          }
          const r = await api(`/api/v1/offers/${offer.id}/price`, { method: 'POST', body: { available: false } });
          totals.checked++;
          if (r.deactivated) totals.deactivated++;
          addRow(offer, money(offer.promoPrice), 'esgotado', 'Desativada: sai das próximas execuções.', 'off');
        } else {
          const original = data.originalPrice && data.originalPrice > data.price ? data.originalPrice : null;
          const r = await api(`/api/v1/offers/${offer.id}/price`, {
            method: 'POST',
            body: { available: true, promoPrice: toApiPrice(data.price), originalPrice: toApiPrice(original) },
          });
          totals.checked++;
          if (r.changed) totals.changed++;
          addRow(offer, money(r.previousPromoPrice), money(r.offer.promoPrice),
            r.changed ? 'Preço atualizado' : 'Sem mudança', r.changed ? 'changed' : '');
        }
      } catch (error) {
        totals.failed++;
        addRow(offer, money(offer.promoPrice), '—', error.message, 'fail');
        if (error.code === 'not-connected') {
          stoppedReason = 'a extensão foi desconectada';
          break;
        }
      }
      if (i < offers.length - 1) await sleep(opts.interval * 1000 + Math.random() * 3000);
    }
  } catch (error) {
    stoppedReason = error.message;
    $('error').textContent = error.message;
  } finally {
    if (workerTab) await chrome.tabs.remove(workerTab).catch(() => {});
    workerTab = null;
    await chrome.storage.local.remove('priceRunActive');
    $('start').hidden = false;
    $('stop').hidden = true;
    const summary = `${totals.checked} conferidas, ${totals.changed} com preço novo, ${totals.deactivated} desativadas${totals.failed ? `, ${totals.failed} com erro` : ''}`;
    if (totals.checked || totals.failed) {
      $('summary').textContent = `Resultado: ${summary}`;
      $('status').textContent = stoppedReason ? `Parou (${stoppedReason}). ${summary}.` : `Concluído: ${summary}.`;
      await chrome.storage.local.set({
        lastPriceRun: { finishedAt: new Date().toISOString(), auto: AUTO, ...totals, stoppedReason },
      });
    }
  }
}

$('start').addEventListener('click', () => run());
$('stop').addEventListener('click', () => {
  stopRequested = true;
  $('status').textContent = 'Parando depois do produto atual…';
});

(async () => {
  await loadOptions();
  if (AUTO) {
    await run();
    // Automática: fecha a aba ao terminar (o resumo fica no painel da extensão).
    if (!$('error').textContent) window.close();
  }
})();
