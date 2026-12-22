// Leitura do produto em páginas de exemplo (HTML mínimo com os seletores reais das lojas).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(new URL('../../frontend/package.json', import.meta.url));
const { JSDOM } = require('jsdom');
const source = readFileSync(new URL('../page/collect.js', import.meta.url), 'utf8');

function collect(url, body) {
  const dom = new JSDOM(`<!doctype html><html><head></head><body>${body}</body></html>`, { url, runScripts: 'outside-only' });
  dom.window.Element.prototype.getClientRects = () => [{}]; // jsdom não faz layout: tudo "visível"
  dom.window.eval(source);
  return dom.window.eval('globalThis.grupixCollect()');
}

test('Amazon: título, preço, preço "de" e imagem em alta', () => {
  const data = collect('https://www.amazon.com.br/Fone/dp/B0ABCDEFGH', `
    <span id="productTitle"> Fone Bluetooth  Pro </span>
    <div id="corePriceDisplay_desktop_feature_div">
      <span class="a-price priceToPay"><span class="a-offscreen">R$ 99,90</span></span>
      <span class="basisPrice">De: <span class="a-price a-text-price" data-a-strike="true"><span class="a-offscreen">R$ 199,90</span></span></span>
    </div>
    <img id="landingImage" data-old-hires="https://m.media-amazon.com/images/I/fone._SL1500_.jpg" src="https://m.media-amazon.com/images/I/fone._SX300_.jpg">`);
  assert.equal(data.store, 'AMAZON');
  assert.equal(data.title, 'Fone Bluetooth Pro');
  assert.equal(data.price, 99.9);
  assert.equal(data.originalPrice, 199.9);
  assert.equal(data.imageUrl, 'https://m.media-amazon.com/images/I/fone._SL1500_.jpg');
});

test('Amazon: lê o "De:" da coluna central mesmo com a caixa de compra antes no HTML', () => {
  const data = collect('https://www.amazon.com.br/dp/B0DKLMV1C9', `
    <div id="desktop_buybox"><div id="corePrice_feature_div">
      <span class="a-price"><span class="a-offscreen">R$1.510,40</span></span>
    </div></div>
    <div id="centerCol">
      <span id="productTitle">Máquina de Lavar</span>
      <div id="apex_desktop"><div id="corePriceDisplay_desktop_feature_div">
        <span class="a-price priceToPay"><span class="a-offscreen"> </span><span class="a-price-whole">1.510<span>,</span></span><span class="a-price-fraction">40</span></span>
        <span class="a-price a-text-price"><span class="a-offscreen">R$1.589,90</span></span>
        <span class="basisPrice">De: <span class="a-price a-text-price" data-a-strike="true"><span class="a-offscreen">R$1.798,95</span></span></span>
      </div></div>
    </div>`);
  assert.equal(data.price, 1510.4);
  assert.equal(data.originalPrice, 1798.95);
});

test('Amazon: sem preço "de" quando não há desconto, e erro sem preço', () => {
  const data = collect('https://www.amazon.com.br/dp/B0ABCDEFGH', `
    <span id="productTitle">Cabo USB</span>
    <div id="corePriceDisplay_desktop_feature_div"><span class="a-price priceToPay"><span class="a-offscreen">R$ 29,90</span></span></div>`);
  assert.equal(data.originalPrice, null);
  assert.throws(() => collect('https://www.amazon.com.br/dp/B0ABCDEFGH', '<span id="productTitle">Cabo</span>'),
    /preço principal/);
  assert.throws(() => collect('https://www.amazon.com.br/s?k=fone', '<div>busca</div>'), /página de um produto/);
});

test('Mercado Livre: preço atual, preço anterior e imagem', () => {
  const money = (f, c, cls = '') => `<span class="andes-money-amount ${cls}"><span class="andes-money-amount__fraction">${f}</span><span class="andes-money-amount__cents">${c}</span></span>`;
  const data = collect('https://www.mercadolivre.com.br/fone/p/MLB123', `
    <h1 class="ui-pdp-title">Fone Sem Fio</h1>
    <div class="ui-pdp-price__main-container">
      <s class="ui-pdp-price__original-value">${money('1.299', '00', 'andes-money-amount--previous')}</s>
      <div class="ui-pdp-price__second-line">${money('899', '90')}</div>
    </div>
    <figure class="ui-pdp-gallery__figure"><img data-zoom="https://http2.mlstatic.com/D_NQ_NP_2X_fone.webp" src="x.jpg"></figure>`);
  assert.equal(data.store, 'MERCADO_LIVRE');
  assert.equal(data.price, 899.9);
  assert.equal(data.originalPrice, 1299);
  assert.equal(data.imageUrl, 'https://http2.mlstatic.com/D_NQ_NP_2X_fone.webp');
});

test('outras lojas e páginas sem produto são recusadas', () => {
  assert.throws(() => collect('https://www.mercadolivre.com.br/ofertas', '<div></div>'), /produto do Mercado Livre/);
  assert.throws(() => collect('https://www.exemplo.com/', '<div></div>'), /Amazon, Mercado Livre ou Shopee/);
});

test('produto esgotado é reconhecido (sem preço e com aviso explícito)', () => {
  const amazon = collect('https://www.amazon.com.br/dp/B0ABCDEFGH', `
    <span id="productTitle">Fone</span><div id="availability"><span>Não disponível.</span></div>`);
  assert.equal(amazon.unavailable, true);
  assert.equal(amazon.price, null);
  const ml = collect('https://www.mercadolivre.com.br/fone/p/MLB123', `
    <h1 class="ui-pdp-title">Fone</h1><div class="andes-message">Publicação pausada</div>`);
  assert.equal(ml.unavailable, true);
  // Sem aviso explícito, continua sendo erro (não desativa por engano)
  assert.throws(() => collect('https://www.mercadolivre.com.br/fone/p/MLB123', '<h1 class="ui-pdp-title">Fone</h1>'),
    /preço principal/);
});
