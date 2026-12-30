/* global chrome */
import { api, getConnection, login, logout, panelUrl, uploadImage } from '../lib/api.js';
import {
  STORE_LABEL, amazonAffiliateLink, cleanProductUrl, cleanTitle, cookieHeader, detectStore, discountPercent, formatPrice,
  parsePrice, shopeeAffiliateLink, since, sourceOf, toApiPrice, validAmazonTag, validMeliAffiliate,
  validShopeeAffiliateId,
} from '../lib/core.js';

const $ = (id) => document.getElementById(id);
const MAX_IMAGE_SIDE = 1600;

let current = null; // produto lido da aba: { store, pageUrl, title, price, originalPrice, imageUrl, tabId }
let collectSeq = 0;
let settings = { amazonTag: '', shopeeAffiliateId: '', lastCampaignId: '' };
let campaigns = [];
let existingOffer = null;
let existingKind = null; // 'source': vinculada a este produto | 'title': mesmo título, sem vínculo

// ---------- Conexão ----------

function showLogin(message = '') {
  $('main-view').hidden = true;
  $('login-view').hidden = false;
  $('logout').hidden = true;
  $('who').textContent = '';
  $('login-error').textContent = message;
}

async function showMain(user) {
  $('login-view').hidden = true;
  $('main-view').hidden = false;
  $('logout').hidden = false;
  $('who').textContent = user ? `${user.name}${user.tenant ? ` · ${user.tenant.name}` : ''}` : '';
  await Promise.all([loadCampaigns(), loadCategories()]);
  await collect();
}

/** Erro de sessão (desconectado pelo painel, senha trocada…) volta para a tela de login. */
function handleAuth(error) {
  if (error?.code === 'not-connected') {
    showLogin(error.message);
    return true;
  }
  return false;
}

$('login-form').addEventListener('submit', async (event) => {
  event.preventDefault();
  const button = $('login-btn');
  button.disabled = true;
  button.textContent = 'Entrando…';
  $('login-error').textContent = '';
  try {
    const user = await login($('server').value, $('email').value.trim(), $('password').value);
    $('password').value = '';
    await showMain(user);
  } catch (error) {
    $('login-error').textContent = error.message;
    if (/endereço|acessar o Grupromo/i.test(error.message)) $('server-box').open = true;
  } finally {
    button.disabled = false;
    button.textContent = 'Entrar';
  }
});

$('logout').addEventListener('click', async () => {
  await logout();
  showLogin();
});

// ---------- Campanhas e categorias ----------

const dateFmt = new Intl.DateTimeFormat('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });

async function loadCampaigns() {
  const select = $('campaign');
  select.length = 1; // mantém "Não incluir"
  try {
    const page = await api('/api/v1/campaigns?view=ALL&size=100');
    campaigns = page.items.filter((c) => c.acceptsOffers);
  } catch (error) {
    if (handleAuth(error)) return;
    $('campaign-hint').textContent = `Não consegui carregar as campanhas: ${error.message}`;
    return;
  }
  for (const c of campaigns) {
    const when = c.status === 'DRAFT' ? 'rascunho' : c.status === 'PAUSED' ? 'pausada' : c.nextRunAt ? `próxima ${dateFmt.format(new Date(c.nextRunAt))}` : '';
    const option = new Option(`${c.name} — ${when} · ${c.offersCount} ofertas`, c.id);
    select.add(option);
  }
  if (campaigns.some((c) => c.id === settings.lastCampaignId)) select.value = settings.lastCampaignId;
  updateCampaignHint();
}

function updateCampaignHint() {
  const id = $('campaign').value;
  $('submit').textContent = id ? 'Criar oferta e incluir na campanha' : 'Criar oferta';
  if (!campaigns.length) {
    $('campaign-hint').textContent = 'Nenhuma campanha em andamento ou rascunho. Crie uma no painel para incluir ofertas daqui.';
  } else if (id) {
    const c = campaigns.find((x) => x.id === id);
    $('campaign-hint').textContent = c?.status === 'DRAFT'
      ? 'A campanha é um rascunho: a oferta é incluída, mas só sai depois que você publicar no painel.'
      : c?.runCount > 0
      ? 'A oferta entra na fila e sai nas próximas rodadas, antes de repetir as já publicadas.'
      : 'A oferta entra na campanha antes da primeira execução.';
  } else {
    $('campaign-hint').textContent = 'A oferta fica salva no Grupromo para usar depois.';
  }
  renderExisting();
}

$('campaign').addEventListener('change', async () => {
  settings.lastCampaignId = $('campaign').value;
  await chrome.storage.local.set({ lastCampaignId: settings.lastCampaignId });
  updateCampaignHint();
});

async function loadCategories() {
  try {
    const list = await api('/api/v1/offers/categories');
    $('categories').replaceChildren(...list.map((c) => new Option(c)));
  } catch (error) {
    handleAuth(error);
  }
}

// ---------- Leitura do produto ----------

function setStatus(text) {
  $('collect-status').textContent = text;
  $('collect-status').hidden = !text;
}

async function activeTab() {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  return tab;
}

async function collect() {
  const seq = ++collectSeq;
  $('offer-form').hidden = true;
  $('done').hidden = true;
  $('submit-error').textContent = '';
  $('existing-result').hidden = true;
  existingOffer = null;
  existingKind = null;
  renderExisting();
  const tab = await activeTab();
  const store = detectStore(tab?.url || '');
  $('store-title').textContent = store ? `Produto da ${STORE_LABEL[store]}` : 'Produto da aba aberta';
  if (!tab?.id || !store) {
    current = null;
    setStatus('Abra a página de um produto da Amazon, Mercado Livre ou Shopee.');
    return;
  }
  setStatus('Lendo o produto…');
  let result;
  try {
    await chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['page/collect.js'] });
    [{ result }] = await chrome.scripting.executeScript({
      target: { tabId: tab.id },
      func: () => {
        try {
          return { data: globalThis.grupixCollect() };
        } catch (error) {
          return { error: error.message };
        }
      },
    });
  } catch {
    result = { error: 'Não consegui ler esta página. Recarregue a aba e tente de novo.' };
  }
  if (seq !== collectSeq) return; // a aba mudou no meio da leitura
  if (!result?.data) {
    current = null;
    setStatus(result?.error || 'Não consegui ler o produto.');
    return;
  }
  current = { ...result.data, tabId: tab.id, source: sourceOf(store, result.data.pageUrl) };
  if (current.unavailable) {
    setStatus(`A ${STORE_LABEL[store]} indica que “${cleanTitle(current.title)}” está esgotado ou indisponível.`);
    await findExisting(seq);
    return;
  }
  fillForm();
  setStatus('');
  $('offer-form').hidden = false;
  await Promise.all([autoLink(seq), findExisting(seq)]);
}

function fillForm() {
  $('title').value = cleanTitle(current.title);
  $('price').value = formatPrice(current.price);
  $('original').value = formatPrice(current.originalPrice);
  $('coupon').value = '';
  $('link').value = '';
  $('use-image').checked = Boolean(current.imageUrl);
  $('use-image').disabled = !current.imageUrl;
  $('image').src = current.imageUrl || '../assets/icon-128.png';
  updateDiscount();
}

function updateDiscount() {
  const pct = discountPercent(parsePrice($('original').value), parsePrice($('price').value));
  $('discount').hidden = !pct;
  $('discount').textContent = pct ? `${pct}% de desconto` : '';
}
$('price').addEventListener('input', updateDiscount);
$('original').addEventListener('input', updateDiscount);

$('recollect').addEventListener('click', () => collect());

// Troca de aba ou de página: lê o novo produto.
let pending;
function scheduleCollect() {
  clearTimeout(pending);
  pending = setTimeout(() => collect(), 400);
}
chrome.tabs.onActivated.addListener(() => !$('main-view').hidden && scheduleCollect());
chrome.tabs.onUpdated.addListener((tabId, info, tab) => {
  if ($('main-view').hidden || !tab.active || info.status !== 'complete') return;
  const same = current && current.tabId === tabId && current.pageUrl.split('#')[0] === (tab.url || '').split('#')[0];
  if (!same) scheduleCollect();
});

// ---------- Link de afiliado ----------

function linkStatus(text, fallback = false) {
  const p = $('link-status');
  p.textContent = text;
  if (fallback) {
    const use = document.createElement('button');
    use.type = 'button';
    use.className = 'link';
    use.textContent = 'usar o link do produto (sem comissão)';
    use.addEventListener('click', () => {
      $('link').value = cleanProductUrl(current.pageUrl, current.store);
      linkStatus('Link do produto, sem afiliado: você não recebe comissão por estas vendas.');
    });
    p.append(' ', use);
  }
}

/**
 * Link pela conta da loja conectada no Grupromo. Devolve `true` se gerou; senão, um aviso para mostrar junto do
 * link gerado do jeito de sempre (vazio quando a loja só não está conectada).
 */
async function linkFromStore(seq) {
  const store = STORE_LABEL[current.store];
  linkStatus(`Gerando o link pela sua conta da ${store}…`);
  let product;
  try {
    const page = await api(`/api/v1/integrations/${current.store}/products?q=${encodeURIComponent(current.source.url)}`, { timeout: 45000 });
    product = page.items[0];
  } catch (error) {
    if (seq !== collectSeq || handleAuth(error)) return true;
    return error.code === 'store-not-connected' ? '' : `A integração com a ${store} falhou: ${error.message}`;
  }
  if (seq !== collectSeq) return true;
  if (!product?.affiliateUrl) {
    return `A API da ${store} não encontrou este produto: a oferta pode sair das campanhas na hora do envio.`;
  }
  if ($('link').value.trim()) return true; // colado enquanto a loja respondia
  $('link').value = product.affiliateUrl;
  const price = parsePrice(product.price);
  if (price && !$('price').value.trim()) {
    $('price').value = formatPrice(price);
    updateDiscount();
  }
  const differs = price && price !== parsePrice($('price').value);
  linkStatus(`Link de afiliado gerado pela sua conta da ${store}.${differs
    ? ` Na API o preço é R$ ${formatPrice(price)}: é ele que vale na hora do envio.` : ''}`);
  return true;
}

async function autoLink(seq) {
  $('gen-link').hidden = current.store !== 'MERCADO_LIVRE';
  if (current.store !== 'MERCADO_LIVRE' && current.source) {
    const result = await linkFromStore(seq);
    if (result === true) return;
    localLink();
    if (result) $('link-status').prepend(`${result} `);
    return;
  }
  if (current.store === 'MERCADO_LIVRE') await generateMeli(seq);
  else localLink();
}

/** Sem a integração: monta o link com a tag ou o ID salvos nos ajustes. */
function localLink() {
  if ($('link').value.trim()) {
    linkStatus('');
    return;
  }
  if (current.store === 'AMAZON') {
    const link = amazonAffiliateLink(current.pageUrl, settings.amazonTag);
    if (link) {
      $('link').value = link;
      linkStatus(`Link gerado com a sua tag ${settings.amazonTag}.`);
    } else {
      linkStatus('Informe sua tag da Amazon em "Ajustes de afiliado" para gerar o link, ou cole o seu.', true);
    }
  } else {
    const link = shopeeAffiliateLink(current.pageUrl, settings.shopeeAffiliateId);
    if (link) {
      $('link').value = link;
      linkStatus('Link gerado com o seu ID de afiliado da Shopee.');
    } else {
      linkStatus('Informe seu ID de afiliado da Shopee em "Ajustes de afiliado" para gerar o link, ou cole o seu.', true);
    }
  }
}

async function generateMeli(seq = collectSeq) {
  const button = $('gen-link');
  button.disabled = true;
  linkStatus('Gerando o link meli.la pela barra de afiliados do Mercado Livre…');
  let result;
  try {
    await chrome.scripting.executeScript({ target: { tabId: current.tabId }, world: 'MAIN', files: ['page/affiliate-meli.js'] });
    [{ result }] = await chrome.scripting.executeScript({
      target: { tabId: current.tabId },
      world: 'MAIN',
      args: [current.pageUrl],
      func: async (url) => {
        try {
          return { link: await globalThis.grupixMeliAffiliate(url) };
        } catch (error) {
          return { error: error.message };
        }
      },
    });
  } catch {
    result = { error: 'Não consegui acessar a página do Mercado Livre.' };
  } finally {
    button.disabled = false;
  }
  if (seq !== collectSeq) return;
  if (result?.link && validMeliAffiliate(result.link)) {
    $('link').value = result.link;
    linkStatus('Link de afiliado gerado pelo Mercado Livre.');
  } else {
    linkStatus(`${result?.error || 'O Mercado Livre não gerou o link.'}`, true);
  }
}
$('gen-link').addEventListener('click', () => generateMeli());

// ---------- Oferta já cadastrada ----------

async function findExisting(seq) {
  try {
    let found = [];
    if (current.source) {
      found = await api(`/api/v1/offers/by-source?key=${encodeURIComponent(current.source.key)}`);
      existingKind = found.length ? 'source' : null;
    }
    if (!found.length) {
      const title = cleanTitle(current.title);
      const page = await api(`/api/v1/offers?size=10&search=${encodeURIComponent(title.slice(0, 60))}`);
      found = page.items.filter((o) => o.title.toLowerCase() === title.toLowerCase() && !o.sourceKey);
      existingKind = found.length ? 'title' : null;
    }
    if (seq !== collectSeq) return;
    existingOffer = found.find((o) => o.status === 'ACTIVE') || found[0] || null;
  } catch (error) {
    if (handleAuth(error)) return;
    existingOffer = null;
  }
  renderExisting();
}

const money = (v) => (v ? `R$ ${formatPrice(Number(v))}` : '—');

function button(text, onClick, className = '') {
  const b = document.createElement('button');
  b.type = 'button';
  b.textContent = text;
  if (className) b.className = className;
  b.addEventListener('click', () => onClick(b));
  return b;
}

function renderExisting() {
  const box = $('existing');
  box.hidden = !existingOffer || !current;
  if (box.hidden) return;
  const o = existingOffer;
  const inactive = o.status !== 'ACTIVE';
  const head = document.createElement('div');
  const prices = document.createElement('div');
  prices.className = 'prices';
  const storeNow = current.unavailable ? 'esgotado' : `${$('price').value ? `R$ ${$('price').value}` : '—'}`;
  prices.textContent = `No Grupromo: ${money(o.promoPrice)}${o.originalPrice ? ` (de ${money(o.originalPrice)})` : ''} · Na loja agora: ${storeNow}`;
  const actions = document.createElement('div');
  actions.className = 'actions';
  if (existingKind === 'source') {
    head.textContent = `Esta oferta já está no Grupromo${inactive ? ' (inativa)' : ''}: “${o.title}”. Preço conferido ${since(o.priceCheckedAt)}.`;
    if (current.unavailable) {
      if (!inactive) actions.append(button('Desativar oferta (esgotada)', (b) => checkPrice(b, { available: false }), 'danger'));
    } else {
      actions.append(button(inactive ? 'Atualizar preço e reativar' : 'Atualizar preço', (b) => checkPrice(b, { reactivate: inactive })));
    }
  } else {
    head.textContent = `Você já tem uma oferta com este título${inactive ? ' (inativa)' : ''}, ainda não ligada a este produto.`;
    if (!current.unavailable) {
      actions.append(button('Ligar a este produto e atualizar o preço', (b) => checkPrice(b, { reactivate: false })));
    }
  }
  const campaignId = $('campaign').value;
  if (campaignId && !inactive && !current.unavailable) {
    actions.append(button('Incluir esta oferta na campanha', (b) => addExistingToCampaign(b)));
  }
  box.replaceChildren(head, prices, actions);
}
$('price').addEventListener('input', () => renderExisting());

/** Atualiza o preço (ou marca esgotado) da oferta existente com o que está na página. */
async function checkPrice(btn, { available = true, reactivate = false }) {
  const body = { available, reactivate, sourceKey: current.source?.key, sourceUrl: current.source?.url };
  if (available) {
    const price = parsePrice($('price').value);
    const original = $('original').value.trim() ? parsePrice($('original').value) : null;
    if (!price) {
      $('submit-error').textContent = 'Informe o preço atual, por exemplo 99,90.';
      return;
    }
    body.promoPrice = toApiPrice(price);
    body.originalPrice = toApiPrice(original && original > price ? original : null);
  }
  btn.disabled = true;
  $('submit-error').textContent = '';
  try {
    const r = await api(`/api/v1/offers/${existingOffer.id}/price`, { method: 'POST', body });
    existingOffer = r.offer;
    existingKind = 'source';
    const result = $('existing-result');
    result.hidden = false;
    result.textContent = r.deactivated
      ? 'Oferta desativada: ela sai das próximas execuções das campanhas.'
      : r.changed
        ? `Preço atualizado: ${money(r.previousPromoPrice)} → ${money(r.offer.promoPrice)}.`
        : 'Preço conferido: continua o mesmo.';
    if (reactivate) result.textContent += ' A oferta voltou a ficar ativa.';
    renderExisting();
  } catch (error) {
    if (!handleAuth(error)) $('submit-error').textContent = error.message;
  } finally {
    btn.disabled = false;
  }
}

async function addExistingToCampaign(btn) {
  const id = $('campaign').value;
  btn.disabled = true;
  $('submit-error').textContent = '';
  try {
    await api(`/api/v1/campaigns/${id}/offers`, { method: 'POST', body: { offerId: existingOffer.id } });
    await done(`A oferta “${existingOffer.title}” foi incluída na campanha “${campaignName(id)}”.`, true);
  } catch (error) {
    if (!handleAuth(error)) $('submit-error').textContent = error.message;
  } finally {
    btn.disabled = false;
  }
}

// ---------- Criar oferta ----------

function campaignName(id) {
  return campaigns.find((c) => c.id === id)?.name || 'campanha';
}

/** Baixa a imagem da loja e converte para JPEG (máx. 1600 px) antes de enviar ao Grupromo. */
async function imageAsJpeg(url) {
  const response = await fetch(url, { credentials: 'omit' });
  const blob = await response.blob();
  if (!response.ok || !blob.type.startsWith('image/')) throw new Error('a loja não devolveu uma imagem');
  const bitmap = await createImageBitmap(blob);
  const scale = Math.min(1, MAX_IMAGE_SIDE / Math.max(bitmap.width, bitmap.height));
  const canvas = new OffscreenCanvas(Math.round(bitmap.width * scale), Math.round(bitmap.height * scale));
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return canvas.convertToBlob({ type: 'image/jpeg', quality: 0.9 });
}

function readForm() {
  const title = cleanTitle($('title').value);
  const price = parsePrice($('price').value);
  const original = $('original').value.trim() ? parsePrice($('original').value) : null;
  const link = $('link').value.trim();
  if (!title) throw new Error('Informe o título.');
  if (!price) throw new Error('Informe o preço atual, por exemplo 99,90.');
  if ($('original').value.trim() && !original) throw new Error('O preço "de" não é um valor válido.');
  if (original && original <= price) throw new Error('O preço "de" precisa ser maior que o preço atual (ou deixe em branco).');
  try {
    if (!/^https?:$/.test(new URL(link).protocol)) throw new Error();
  } catch {
    throw new Error('Informe o link de afiliado (ou use o link do produto).');
  }
  return {
    title,
    promoPrice: toApiPrice(price),
    originalPrice: toApiPrice(original),
    coupon: $('coupon').value.trim() || null,
    category: $('category').value.trim() || null,
    productUrl: link,
    marketplace: current.store,
    status: 'ACTIVE',
    sourceKey: current.source?.key ?? null,
    sourceUrl: current.source?.url ?? null,
  };
}

$('offer-form').addEventListener('submit', async (event) => {
  event.preventDefault();
  if (!current) return;
  const button = $('submit');
  $('submit-error').textContent = '';
  let body;
  try {
    body = readForm();
  } catch (error) {
    $('submit-error').textContent = error.message;
    return;
  }
  const campaignId = $('campaign').value;
  button.disabled = true;
  const notes = [];
  try {
    if ($('use-image').checked && current.imageUrl) {
      button.textContent = 'Enviando a imagem…';
      try {
        body.imageId = (await uploadImage(await imageAsJpeg(current.imageUrl))).id;
      } catch (error) {
        if (handleAuth(error)) return;
        notes.push(`A imagem não foi enviada (${error.message}); a oferta ficou sem imagem.`);
      }
    }
    button.textContent = 'Criando a oferta…';
    const offer = await api('/api/v1/offers', { method: 'POST', body });
    let text = `Oferta “${offer.title}” criada.`;
    let inCampaign = false;
    if (campaignId) {
      button.textContent = 'Incluindo na campanha…';
      try {
        await api(`/api/v1/campaigns/${campaignId}/offers`, { method: 'POST', body: { offerId: offer.id } });
        text = `Oferta “${offer.title}” criada e incluída na campanha “${campaignName(campaignId)}”.`;
        inCampaign = true;
      } catch (error) {
        notes.push(`Ela não entrou na campanha: ${error.message}`);
      }
    }
    await done([text, ...notes].join(' '), inCampaign);
    loadCategories();
  } catch (error) {
    if (!handleAuth(error)) $('submit-error').textContent = error.message;
  } finally {
    button.disabled = false;
    updateCampaignHint();
  }
});

async function done(text, campaign) {
  $('offer-form').hidden = true;
  $('existing').hidden = true;
  $('done').hidden = false;
  $('done-text').textContent = text;
  $('open-offers').href = await panelUrl('/ofertas');
  $('open-campaign').href = await panelUrl('/campanhas');
  $('open-campaign').hidden = !campaign;
  setStatus('Abra outro produto ou clique em "Ler de novo".');
  if (campaign) loadCampaigns(); // atualiza a contagem de ofertas
}

// ---------- Atualização de preços em lote ----------

$('open-batch').addEventListener('click', () => chrome.tabs.create({ url: chrome.runtime.getURL('batch/batch.html') }));

async function showLastRun() {
  const { lastPriceRun } = await chrome.storage.local.get('lastPriceRun');
  if (!lastPriceRun) return;
  const r = lastPriceRun;
  $('last-run').textContent = `Última conferência ${since(r.finishedAt)}${r.auto ? ' (automática)' : ''}: ${r.checked} conferidas, ${r.changed} com preço novo, ${r.deactivated} desativadas${r.failed ? `, ${r.failed} com erro` : ''}.`;
}
chrome.storage.onChanged.addListener((changes) => {
  if (changes.lastPriceRun) showLastRun();
});

// ---------- Ajustes ----------

$('save-settings').addEventListener('click', async () => {
  const tag = $('amazon-tag').value.trim();
  const shopee = $('shopee-id').value.trim();
  if (tag && !validAmazonTag(tag)) {
    $('settings-status').textContent = 'Tag da Amazon inválida (ex.: meusite-20).';
    return;
  }
  if (shopee && !validShopeeAffiliateId(shopee)) {
    $('settings-status').textContent = 'O ID de afiliado da Shopee tem só números.';
    return;
  }
  settings.amazonTag = tag;
  settings.shopeeAffiliateId = shopee;
  await chrome.storage.local.set({ amazonTag: tag, shopeeAffiliateId: shopee });
  $('settings-status').textContent = 'Salvo.';
  if (current && current.store !== 'MERCADO_LIVRE' && !$('offer-form').hidden) {
    $('link').value = '';
    autoLink(collectSeq);
  }
});

// ---------- Login do Mercado Livre ----------

$('send-meli').addEventListener('click', async () => {
  const status = $('meli-status');
  // Precisa ser a primeira chamada: o Chrome só mostra o pedido de permissão em resposta direta ao clique.
  const granted = await chrome.permissions.request({ permissions: ['cookies'] }).catch(() => false);
  if (!granted) {
    status.textContent = 'Sem a permissão de cookies não dá para enviar o login.';
    return;
  }
  $('send-meli').disabled = true;
  status.textContent = 'Enviando e testando com uma das suas ofertas…';
  try {
    const secret = cookieHeader(await chrome.cookies.getAll({ url: 'https://www.mercadolivre.com.br/' }));
    if (!secret) throw new Error('Entre na sua conta do Mercado Livre neste navegador e tente de novo.');
    await api('/api/v1/integrations/MERCADO_LIVRE', { method: 'PUT', body: { credentialId: 'sessao', secret }, timeout: 60000 });
    status.textContent = 'Conectado: o Grupromo conseguiu ler o preço de uma oferta e vai conferir as outras antes de cada envio.';
  } catch (error) {
    if (!handleAuth(error)) status.textContent = error.message;
  } finally {
    $('send-meli').disabled = false;
    // A permissão só serve para este envio.
    await chrome.permissions.remove({ permissions: ['cookies'] }).catch(() => {});
  }
});

// ---------- Início ----------

(async () => {
  const saved = await chrome.storage.local.get(['amazonTag', 'shopeeAffiliateId', 'lastCampaignId']);
  settings = { amazonTag: saved.amazonTag || '', shopeeAffiliateId: saved.shopeeAffiliateId || '', lastCampaignId: saved.lastCampaignId || '' };
  $('amazon-tag').value = settings.amazonTag;
  $('shopee-id').value = settings.shopeeAffiliateId;
  const conn = await getConnection();
  $('server').value = conn.server;
  showLastRun();
  if (!conn.token) {
    showLogin();
    return;
  }
  try {
    await showMain(conn.user);
  } catch (error) {
    if (!handleAuth(error)) setStatus(error.message);
  }
})();
