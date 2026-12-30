import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  amazonAffiliateLink, amazonAsin, cleanProductUrl, cleanTitle, detectStore, discountPercent, formatPrice,
  parsePrice, problemMessage, serverOrigin, shopeeAffiliateLink, shopeeIds, toApiPrice, validMeliAffiliate,
  validOriginal,
} from '../lib/core.js';

test('detecta a loja pelo domínio (só https)', () => {
  assert.equal(detectStore('https://www.amazon.com.br/dp/B0ABCDEFGH'), 'AMAZON');
  assert.equal(detectStore('https://produto.mercadolivre.com.br/MLB-123'), 'MERCADO_LIVRE');
  assert.equal(detectStore('https://shopee.com.br/x-i.1.2'), 'SHOPEE');
  assert.equal(detectStore('https://amazon.com.br.golpe.com/dp/x'), null);
  assert.equal(detectStore('http://www.amazon.com.br/dp/x'), null);
  assert.equal(detectStore('chrome://extensions'), null);
});

test('lê preços no formato brasileiro e numérico', () => {
  assert.equal(parsePrice('R$ 1.299,90'), 1299.9);
  assert.equal(parsePrice('R$\u00a099,00'), 99);
  assert.equal(parsePrice('49,9 no Pix'), null);
  assert.equal(parsePrice('1299.90'), 1299.9);
  assert.equal(parsePrice('R$ 1.299'), 1299);
  assert.equal(parsePrice(0), null);
  assert.equal(parsePrice('grátis'), null);
  assert.equal(toApiPrice(1299.9), '1299.90');
  assert.equal(formatPrice(1299.9), '1.299,90');
});

test('preço "de" só vale quando é maior que o atual', () => {
  assert.equal(validOriginal(200, 150), 200);
  assert.equal(validOriginal(150, 150), null);
  assert.equal(validOriginal(null, 150), null);
  assert.equal(discountPercent(199.9, 99.9), 50);
});

test('Amazon: ASIN e link com a tag do associado', () => {
  const url = 'https://www.amazon.com.br/Fone-Bluetooth/dp/B0ABCDEFGH/ref=sr_1_1?keywords=fone&th=1';
  assert.equal(amazonAsin(url), 'B0ABCDEFGH');
  assert.equal(amazonAffiliateLink(url, 'meusite-20'), 'https://www.amazon.com.br/dp/B0ABCDEFGH?tag=meusite-20');
  assert.equal(amazonAffiliateLink(url, 'tag inválida'), null);
  assert.equal(amazonAffiliateLink('https://www.amazon.com.br/s?k=fone', 'meusite-20'), null);
  assert.equal(cleanProductUrl(url, 'AMAZON'), 'https://www.amazon.com.br/dp/B0ABCDEFGH');
});

test('Shopee: ids do produto e link de afiliado', () => {
  const url = 'https://shopee.com.br/Fone-Bluetooth-i.123456.987654321?sp_atk=abc';
  assert.deepEqual(shopeeIds(url), { shop: '123456', item: '987654321' });
  assert.deepEqual(shopeeIds('https://shopee.com.br/product/11/22'), { shop: '11', item: '22' });
  assert.equal(shopeeAffiliateLink(url, '18312345678'),
    'https://s.shopee.com.br/an_redir?origin_link=https%3A%2F%2Fshopee.com.br%2Fproduct%2F123456%2F987654321&affiliate_id=18312345678');
  assert.equal(shopeeAffiliateLink(url, 'abc'), null);
  assert.equal(cleanProductUrl(url, 'SHOPEE'), 'https://shopee.com.br/product/123456/987654321');
});

test('Mercado Livre: só aceita links meli.la', () => {
  assert.ok(validMeliAffiliate('https://meli.la/2AbCdEf'));
  assert.ok(!validMeliAffiliate('https://meli.la.golpe.com/2AbCdEf'));
  assert.ok(!validMeliAffiliate('http://meli.la/2AbCdEf'));
});

test('título e endereço do servidor', () => {
  assert.equal(cleanTitle('  Fone   Bluetooth \n Pro '), 'Fone Bluetooth Pro');
  assert.equal(cleanTitle('x'.repeat(200)).length, 158);
  assert.equal(serverOrigin('http://localhost:8080/ofertas'), 'http://localhost:8080');
  assert.equal(serverOrigin('https://app.grupix.com.br'), 'https://app.grupix.com.br');
  assert.throws(() => serverOrigin('http://app.grupix.com.br'));
  assert.throws(() => serverOrigin('https://user:pw@app.grupix.com.br'));
});

test('mensagens de erro da API', () => {
  assert.equal(problemMessage({ detail: 'Um ou mais campos são inválidos.', errors: { title: 'Informe o título' } }, 400),
    'Um ou mais campos são inválidos. Informe o título');
  assert.equal(problemMessage({ detail: 'Oferta não encontrada.' }, 404), 'Oferta não encontrada.');
  assert.equal(problemMessage(null, 401), 'Sua conexão expirou. Entre novamente.');
});

import { since, sourceOf } from '../lib/core.js';

test('produto de origem: chave e página limpa por loja', () => {
  assert.deepEqual(sourceOf('AMAZON', 'https://www.amazon.com.br/Fone/dp/B0ABCDEFGH/ref=x?th=1'),
    { key: 'AMAZON:B0ABCDEFGH', url: 'https://www.amazon.com.br/dp/B0ABCDEFGH' });
  assert.deepEqual(sourceOf('SHOPEE', 'https://shopee.com.br/Fone-i.11.22?sp=1'),
    { key: 'SHOPEE:11:22', url: 'https://shopee.com.br/product/11/22' });
  assert.deepEqual(sourceOf('MERCADO_LIVRE', 'https://produto.mercadolivre.com.br/MLB-1234567890-fone-_JM#reco'),
    { key: 'MERCADO_LIVRE:MLB1234567890', url: 'https://produto.mercadolivre.com.br/MLB-1234567890-fone-_JM' });
  assert.deepEqual(sourceOf('MERCADO_LIVRE', 'https://www.mercadolivre.com.br/fone/p/MLB25432123?pdp_filters=x'),
    { key: 'MERCADO_LIVRE:MLB25432123', url: 'https://www.mercadolivre.com.br/fone/p/MLB25432123' });
  assert.equal(sourceOf('MERCADO_LIVRE', 'https://www.mercadolivre.com.br/ofertas'), null);
});

test('tempo desde a última conferência', () => {
  const now = Date.parse('2026-12-17T12:00:00Z');
  assert.equal(since(null, now), 'nunca');
  assert.equal(since('2026-12-17T11:58:00Z', now), 'agora há pouco');
  assert.equal(since('2026-12-17T09:00:00Z', now), 'há 3 h');
  assert.equal(since('2026-12-14T12:00:00Z', now), 'há 3 dias');
});

test('cookies viram um cabeçalho, sem valores que o quebrariam', async () => {
  const { cookieHeader } = await import('../lib/core.js');
  assert.equal(cookieHeader([{ name: 'ssid', value: 'a=b' }, { name: 'x', value: 'q\r\nY: 1' }, { name: '_csrf', value: '' }]), 'ssid=a=b; _csrf=');
  assert.equal(cookieHeader([]), '');
});
