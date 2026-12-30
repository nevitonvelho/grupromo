// Funções puras (sem chrome.* nem DOM): testadas com `node --test tests/`.

/** Loja do Grupromo a partir do endereço da página. */
export function detectStore(url) {
  let host;
  try {
    const u = new URL(url);
    if (u.protocol !== 'https:') return null;
    host = u.hostname.toLowerCase();
  } catch {
    return null;
  }
  const is = (domain) => host === domain || host.endsWith(`.${domain}`);
  if (is('amazon.com.br')) return 'AMAZON';
  if (is('mercadolivre.com.br')) return 'MERCADO_LIVRE';
  if (is('shopee.com.br')) return 'SHOPEE';
  return null;
}

export const STORE_LABEL = { AMAZON: 'Amazon', MERCADO_LIVRE: 'Mercado Livre', SHOPEE: 'Shopee' };

/** "R$ 1.299,90" | "1299.90" | 1299.9 → 1299.9 (null se não for um preço válido). */
export function parsePrice(raw) {
  if (raw === null || raw === undefined) return null;
  if (typeof raw === 'number') return Number.isFinite(raw) && raw > 0 ? round2(raw) : null;
  const text = String(raw).replace(/\s+/g, ' ').trim();
  const br = text.match(/(\d{1,3}(?:\.\d{3})+|\d+),(\d{2})(?!\d)/);
  if (br) return positive(Number(`${br[1].replaceAll('.', '')}.${br[2]}`));
  const plain = text.match(/^(?:R\$\s*)?(\d+)(?:\.(\d{1,2}))?$/);
  if (plain) return positive(Number(`${plain[1]}.${(plain[2] || '0').padEnd(2, '0')}`));
  const integer = text.match(/^R\$\s*(\d{1,3}(?:\.\d{3})+|\d+)$/);
  if (integer) return positive(Number(integer[1].replaceAll('.', '')));
  return null;
}

function positive(n) {
  return Number.isFinite(n) && n > 0 ? round2(n) : null;
}

function round2(n) {
  return Math.round(n * 100) / 100;
}

/** Preço "de" só vale se for maior que o preço atual (senão a oferta não mostra preço riscado). */
export function validOriginal(original, price) {
  return original && price && original > price ? original : null;
}

/** Valor em formato aceito pela API (string com 2 casas). */
export function toApiPrice(n) {
  return n ? n.toFixed(2) : null;
}

/** Formata para exibição: 1299.9 → "1.299,90". */
export function formatPrice(n) {
  return n ? n.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : '';
}

export function discountPercent(original, price) {
  const o = validOriginal(original, price);
  return o ? Math.floor(((o - price) / o) * 100) : null;
}

/** ASIN do produto na URL da Amazon. */
export function amazonAsin(url) {
  try {
    const u = new URL(url);
    return u.pathname.match(/\/(?:dp|gp\/product|gp\/aw\/d)\/([A-Z0-9]{10})(?:[/?]|$)/i)?.[1].toUpperCase() ?? null;
  } catch {
    return null;
  }
}

/** Tag de associado: letras, números e hífen (ex.: "meusite-20"). */
export function validAmazonTag(tag) {
  return /^[a-z0-9][a-z0-9-]{1,62}$/i.test(String(tag || '').trim());
}

/** Link de associado da Amazon: página do produto com a sua tag. */
export function amazonAffiliateLink(url, tag) {
  const asin = amazonAsin(url);
  if (!asin || !validAmazonTag(tag)) return null;
  return `https://www.amazon.com.br/dp/${asin}?tag=${encodeURIComponent(tag.trim())}`;
}

/** Loja e item da Shopee: /product/<loja>/<item> ou ...-i.<loja>.<item>. */
export function shopeeIds(url) {
  try {
    const u = new URL(url);
    const m = u.pathname.match(/\/product\/(\d+)\/(\d+)(?:\/|$)/) || u.pathname.match(/-i\.(\d+)\.(\d+)(?:\/|$)/);
    return m ? { shop: m[1], item: m[2] } : null;
  } catch {
    return null;
  }
}

export function validShopeeAffiliateId(id) {
  return /^\d{5,20}$/.test(String(id || '').trim());
}

/** Link longo de afiliado da Shopee (o mesmo formato do "Link personalizado" do portal). */
export function shopeeAffiliateLink(url, affiliateId) {
  const ids = shopeeIds(url);
  if (!ids || !validShopeeAffiliateId(affiliateId)) return null;
  const origin = `https://shopee.com.br/product/${ids.shop}/${ids.item}`;
  return `https://s.shopee.com.br/an_redir?origin_link=${encodeURIComponent(origin)}&affiliate_id=${affiliateId.trim()}`;
}

/** Link curto de afiliado do Mercado Livre (meli.la). */
export function validMeliAffiliate(url) {
  try {
    const u = new URL(String(url || '').trim());
    return u.protocol === 'https:' && u.hostname === 'meli.la' && /^\/[A-Za-z0-9_-]+\/?$/.test(u.pathname);
  } catch {
    return false;
  }
}

/** Link de produto "limpo" (sem rastreadores), usado quando não há afiliado. */
export function cleanProductUrl(url, store) {
  try {
    const u = new URL(url);
    if (store === 'AMAZON') {
      const asin = amazonAsin(url);
      return asin ? `https://www.amazon.com.br/dp/${asin}` : `${u.origin}${u.pathname}`;
    }
    if (store === 'SHOPEE') {
      const ids = shopeeIds(url);
      return ids ? `https://shopee.com.br/product/${ids.shop}/${ids.item}` : `${u.origin}${u.pathname}`;
    }
    return `${u.origin}${u.pathname}`;
  } catch {
    return url;
  }
}

/** Título da oferta: espaços normalizados e limite da API (160). */
export function cleanTitle(title) {
  const t = String(title || '').replace(/\s+/g, ' ').trim();
  return t.length > 160 ? `${t.slice(0, 157).trimEnd()}…` : t;
}

/** Endereço do Grupromo em produção. */
export const DEFAULT_SERVER = 'https://app.grupromo.com.br';

/** Valida um endereço de servidor do Grupromo: https, ou http em localhost. */
export function serverOrigin(raw) {
  let u;
  try {
    u = new URL(String(raw || '').trim());
  } catch {
    throw new Error('Informe o endereço do Grupromo, por exemplo https://app.seudominio.com.br');
  }
  const local = ['localhost', '127.0.0.1'].includes(u.hostname);
  if (u.username || u.password || !(u.protocol === 'https:' || (u.protocol === 'http:' && local))) {
    throw new Error('Use o endereço https do Grupromo (ou http://localhost durante os testes).');
  }
  return u.origin;
}

/** Mensagem de um erro da API (RFC 9457): detail + primeiro erro de campo. */
export function problemMessage(body, status) {
  if (body && typeof body === 'object') {
    const field = body.errors && typeof body.errors === 'object' ? Object.values(body.errors)[0] : null;
    if (body.detail) return field && !String(body.detail).includes(field) ? `${body.detail} ${field}` : body.detail;
    if (field) return field;
  }
  if (status === 401) return 'Sua conexão expirou. Entre novamente.';
  if (status === 403) return 'A extensão não tem permissão para esta ação.';
  return `O Grupromo respondeu com erro (HTTP ${status}).`;
}

/**
 * Produto de origem da oferta: chave estável por loja + página limpa (sem afiliado), usada para
 * reconhecer a oferta ao abrir o produto e para conferir o preço depois.
 */
export function sourceOf(store, url) {
  if (store === 'AMAZON') {
    const asin = amazonAsin(url);
    return asin ? { key: `AMAZON:${asin}`, url: `https://www.amazon.com.br/dp/${asin}` } : null;
  }
  if (store === 'SHOPEE') {
    const ids = shopeeIds(url);
    return ids ? { key: `SHOPEE:${ids.shop}:${ids.item}`, url: `https://shopee.com.br/product/${ids.shop}/${ids.item}` } : null;
  }
  if (store === 'MERCADO_LIVRE') {
    try {
      const u = new URL(url);
      const id = u.pathname.match(/MLB-?(\d{5,15})/i)?.[1];
      return id ? { key: `MERCADO_LIVRE:MLB${id}`, url: `${u.origin}${u.pathname}` } : null;
    } catch {
      return null;
    }
  }
  return null;
}

/** "há 3 h", "há 2 dias", "agora há pouco". */
export function since(iso, now = Date.now()) {
  if (!iso) return 'nunca';
  const minutes = Math.max(0, Math.round((now - Date.parse(iso)) / 60000));
  if (minutes < 5) return 'agora há pouco';
  if (minutes < 60) return `há ${minutes} min`;
  const hours = Math.round(minutes / 60);
  if (hours < 48) return `há ${hours} h`;
  return `há ${Math.round(hours / 24)} dias`;
}

/** Cookies do navegador no formato do cabeçalho HTTP; ignora os que não cabem nele. */
export function cookieHeader(cookies) {
  return cookies.filter((c) => /^[\x21-\x7E]+$/.test(c.name) && /^[\x20-\x7E]*$/.test(c.value))
    .map((c) => `${c.name}=${c.value}`).join('; ');
}
