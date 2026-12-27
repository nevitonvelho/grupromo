// Link de afiliado no painel: pela loja conectada no Grupromo ou, sem ela, do jeito de sempre.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(new URL('../../frontend/package.json', import.meta.url));
const { JSDOM } = require('jsdom');
const html = readFileSync(new URL('../panel/panel.html', import.meta.url), 'utf8').replace(/<script.*<\/script>/, '');
let run = 0;

/** Abre o painel numa página de produto; `store` responde à consulta na loja conectada. */
async function open({ url, store, price = 99.9 }) {
  const { window } = new JSDOM(html, { url: 'https://extensao.test/panel/panel.html' });
  const requests = [];
  const event = { addListener() {} };
  const saved = { serverMigrated: true, server: 'https://app.grupromo.com.br', extensionToken: 't', user: { name: 'Ana' },
    amazonTag: 'manual-20', shopeeAffiliateId: '12345678' };
  Object.assign(globalThis, {
    window, document: window.document, Option: window.Option,
    chrome: {
      storage: { local: { get: async () => saved, set: async () => {} }, onChanged: event },
      tabs: { query: async () => [{ id: 1, url }], onActivated: event, onUpdated: event },
      scripting: { executeScript: async (o) => (o.func ? [{ result: { data: { store: url.includes('amazon') ? 'AMAZON' : 'SHOPEE',
        pageUrl: url, title: 'Fone', price, originalPrice: null, imageUrl: null } } }] : []) },
    },
    fetch: async (target) => {
      const { pathname, searchParams } = new URL(target);
      const json = (status, body) => ({ ok: status < 400, status, json: async () => body });
      if (pathname.startsWith('/api/v1/integrations/')) {
        requests.push(`${pathname}?q=${searchParams.get('q')}`);
        return json(...store);
      }
      if (pathname.endsWith('/extension/token')) return json(200, { accessToken: 'a', expiresAt: new Date(Date.now() + 9e5).toISOString(), user: saved.user });
      if (pathname.endsWith('/by-source') || pathname.endsWith('/categories')) return json(200, []);
      return json(200, { items: [] });
    },
  });
  await import(`../panel/panel.js?${++run}`);
  const text = () => window.document.getElementById('link-status').textContent;
  for (let i = 0; i < 100 && (!text() || text().startsWith('Gerando')); i++) await new Promise((r) => setTimeout(r, 10));
  return { link: window.document.getElementById('link').value, price: window.document.getElementById('price').value, status: text(), requests };
}

const AMAZON = 'https://www.amazon.com.br/Fone/dp/B0ABCDEFGH?ref=x';

test('loja conectada: usa o link da API e avisa se o preço dela é outro', async () => {
  const r = await open({ url: AMAZON, store: [200, { items: [{ affiliateUrl: 'https://www.amazon.com.br/dp/B0ABCDEFGH?tag=empresa-20', price: 89.9 }] }] });
  assert.deepEqual(r.requests, ['/api/v1/integrations/AMAZON/products?q=https://www.amazon.com.br/dp/B0ABCDEFGH']);
  assert.equal(r.link, 'https://www.amazon.com.br/dp/B0ABCDEFGH?tag=empresa-20');
  assert.equal(r.price, '99,90'); // o formulário continua com o preço da página
  assert.match(r.status, /sua conta da Amazon.*R\$ 89,90/);
});

test('Shopee conectada: link curto da API; preço que faltou na página vem dela', async () => {
  const r = await open({ url: 'https://shopee.com.br/Fone-i.9.2', price: null, store: [200, { items: [{ affiliateUrl: 'https://s.shopee.com.br/abc', price: 50 }] }] });
  assert.equal(r.link, 'https://s.shopee.com.br/abc');
  assert.equal(r.price, '50,00');
  assert.equal(r.status, 'Link de afiliado gerado pela sua conta da Shopee.');
});

test('loja não conectada: gera com a tag dos ajustes, como antes', async () => {
  const r = await open({ url: AMAZON, store: [409, { code: 'store-not-connected', detail: 'Conecte' }] });
  assert.equal(r.link, 'https://www.amazon.com.br/dp/B0ABCDEFGH?tag=manual-20');
  assert.equal(r.status, 'Link gerado com a sua tag manual-20.');
});

test('API com falha ou sem o produto: gera como antes e diz por quê', async () => {
  const failed = await open({ url: AMAZON, store: [502, { code: 'store-unavailable', detail: 'A Amazon não respondeu.' }] });
  assert.match(failed.link, /tag=manual-20$/);
  assert.match(failed.status, /falhou: A Amazon não respondeu\. Link gerado com a sua tag/);
  const missing = await open({ url: 'https://shopee.com.br/Fone-i.9.2', store: [200, { items: [] }] });
  assert.match(missing.link, /affiliate_id=12345678$/);
  assert.match(missing.status, /não encontrou este produto.*ID de afiliado da Shopee/);
});
