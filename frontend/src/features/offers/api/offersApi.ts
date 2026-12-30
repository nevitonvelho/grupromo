import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';

export type Marketplace =
  | 'AMAZON' | 'MERCADO_LIVRE' | 'SHOPEE' | 'MAGALU' | 'ALIEXPRESS' | 'SHEIN' | 'AMERICANAS' | 'CASAS_BAHIA'
  | 'KABUM' | 'NETSHOES' | 'OTHER';
export type OfferStatus = 'ACTIVE' | 'INACTIVE';

export interface Offer {
  id: string;
  title: string;
  description?: string;
  originalPrice?: number;
  /** Ausente nos cupons. */
  promoPrice?: number;
  discountPercent?: number;
  coupon?: string;
  productUrl: string;
  marketplace: Marketplace;
  marketplaceLabel: string;
  category?: string;
  imageId?: string;
  status: OfferStatus;
  /** Produto na loja, ligado pela extensão (permite conferir o preço). */
  sourceKey?: string;
  sourceUrl?: string;
  priceCheckedAt?: string;
  /** Por que saiu das campanhas sozinha: produto esgotado ou que não existe mais na loja. */
  unavailableReason?: string;
  /** Cupom da loja: sem preço, com compra mínima e validade. */
  couponDeal?: boolean;
  minPurchase?: number;
  validUntil?: string;
  createdAt: string;
  updatedAt: string;
}

/** Depois deste tempo sem conferência, o preço de uma oferta ligada à loja é considerado desatualizado. */
export const PRICE_STALE_HOURS = 24;

/** Situação do preço de uma oferta ligada a um produto da loja ({@code null} se não está ligada). */
export function priceFreshness(o: { sourceUrl?: string; linked?: boolean; priceCheckedAt?: string }, now = Date.now()) {
  if (!o.sourceUrl && !o.linked) return null;
  if (!o.priceCheckedAt) return { stale: true, label: 'Preço nunca conferido' };
  const hours = (now - Date.parse(o.priceCheckedAt)) / 3_600_000;
  const ago = hours < 1 ? 'há menos de 1 h' : hours < 48 ? `há ${Math.round(hours)} h` : `há ${Math.round(hours / 24)} dias`;
  return { stale: hours > PRICE_STALE_HOURS, label: `Preço conferido ${ago}` };
}

export interface OfferInput {
  title: string;
  description?: string;
  originalPrice?: number;
  promoPrice: number;
  coupon?: string;
  productUrl: string;
  marketplace?: Marketplace;
  category?: string;
  imageId?: string;
  status: OfferStatus;
  /** Produto na loja, quando a oferta vem da busca. */
  sourceKey?: string;
  sourceUrl?: string;
}

export interface CouponInput {
  /** O desconto: "R$ 20 OFF em eletrônicos". */
  title: string;
  coupon?: string;
  productUrl: string;
  marketplace?: Marketplace;
  minPurchase?: number;
  validUntil?: string;
  description?: string;
  imageId?: string;
  status: OfferStatus;
}

export interface OfferPage {
  items: Offer[];
  total: number;
  page: number;
  size: number;
}

export interface OfferFilters {
  search?: string;
  marketplace?: Marketplace;
  status?: OfferStatus;
  /** Só as que saíram das campanhas porque o produto acabou na loja. */
  unavailable?: boolean;
  /** Cupons no lugar das ofertas de produto. */
  coupons?: boolean;
  page: number;
  size: number;
}

export interface MediaInfo {
  id: string;
  contentType: string;
  sizeBytes: number;
  width: number;
  height: number;
}

export interface MessageTemplate {
  id: string;
  name: string;
  body: string;
  isDefault: boolean;
  updatedAt: string;
}

export interface TemplateVariable {
  name: string;
  description: string;
}

export interface OfferDraft {
  title?: string;
  description?: string;
  originalPrice?: number;
  promoPrice?: number;
  coupon?: string;
  productUrl?: string;
  marketplace?: Marketplace;
  category?: string;
  hasImage: boolean;
  couponDeal?: boolean;
  minPurchase?: number;
  validUntil?: string;
}

export interface PreviewRequest {
  body?: string;
  templateId?: string;
  offerId?: string;
  offer?: OfferDraft;
}

export interface PreviewResponse {
  text: string;
  length: number;
  limit: number;
  exceedsLimit: boolean;
  hasImage: boolean;
  unknownVariables: string[];
}

/** Lojas na ordem exibida (o backend detecta a loja pelo link quando não é informada). */
export const MARKETPLACES: { value: Marketplace; label: string; color: string }[] = [
  { value: 'AMAZON', label: 'Amazon', color: 'orange' },
  { value: 'MERCADO_LIVRE', label: 'Mercado Livre', color: 'gold' },
  { value: 'SHOPEE', label: 'Shopee', color: 'volcano' },
  { value: 'MAGALU', label: 'Magalu', color: 'blue' },
  { value: 'ALIEXPRESS', label: 'AliExpress', color: 'red' },
  { value: 'SHEIN', label: 'Shein', color: 'default' },
  { value: 'AMERICANAS', label: 'Americanas', color: 'red' },
  { value: 'CASAS_BAHIA', label: 'Casas Bahia', color: 'geekblue' },
  { value: 'KABUM', label: 'KaBuM!', color: 'orange' },
  { value: 'NETSHOES', label: 'Netshoes', color: 'purple' },
  { value: 'OTHER', label: 'Outra loja', color: 'default' },
];

const DOMAINS: [Marketplace, string[]][] = [
  ['AMAZON', ['amazon.com.br', 'amazon.com', 'amzn.to', 'a.co']],
  ['MERCADO_LIVRE', ['mercadolivre.com.br', 'mercadolivre.com', 'mercadolibre.com', 'meli.la']],
  ['SHOPEE', ['shopee.com.br', 'shp.ee']],
  ['MAGALU', ['magazineluiza.com.br', 'magalu.com', 'magalu.com.br']],
  ['ALIEXPRESS', ['aliexpress.com', 'aliexpress.us']],
  ['SHEIN', ['shein.com', 'shein.com.br']],
  ['AMERICANAS', ['americanas.com.br']],
  ['CASAS_BAHIA', ['casasbahia.com.br']],
  ['KABUM', ['kabum.com.br']],
  ['NETSHOES', ['netshoes.com.br']],
];

/** Sugere a loja pelo domínio do link (mesma regra do backend). */
export function detectMarketplace(url: string): Marketplace | undefined {
  let host: string;
  try {
    host = new URL(url.trim()).hostname.toLowerCase();
  } catch {
    return undefined;
  }
  for (const [m, domains] of DOMAINS) {
    if (domains.some((d) => host === d || host.endsWith(`.${d}`))) return m;
  }
  return 'OTHER';
}

const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
export const formatBRL = (value?: number) => (value == null ? '' : brl.format(value));

export function discountOf(original?: number, promo?: number): number | undefined {
  if (!original || !promo || promo >= original) return undefined;
  return Math.floor(((original - promo) / original) * 100);
}

export const offerKeys = {
  all: ['offers'] as const,
  list: (f: OfferFilters) => ['offers', 'list', f] as const,
  categories: ['offers', 'categories'] as const,
  templates: ['templates'] as const,
  variables: ['templates', 'variables'] as const,
};

export const offersApi = {
  list: (f: OfferFilters) => http.get<OfferPage>('/offers', { params: f }).then((r) => r.data),
  create: (input: OfferInput) => http.post<Offer>('/offers', input).then((r) => r.data),
  update: (id: string, input: OfferInput) => http.put<Offer>(`/offers/${id}`, input).then((r) => r.data),
  createCoupon: (input: CouponInput) => http.post<Offer>('/coupons', input).then((r) => r.data),
  updateCoupon: (id: string, input: CouponInput) => http.put<Offer>(`/coupons/${id}`, input).then((r) => r.data),
  duplicate: (id: string) => http.post<Offer>(`/offers/${id}/duplicate`).then((r) => r.data),
  /** Confere agora na API da loja; a loja pode demorar. */
  storeCheck: (id: string) => http.post<Offer>(`/offers/${id}/store-check`, null, { timeout: 45_000 }).then((r) => r.data),
  remove: (id: string) => http.delete<void>(`/offers/${id}`),
  /** Todas as ofertas do filtro, além da página (até 2000). */
  ids: (f: Omit<OfferFilters, 'page' | 'size'>) => http.get<string[]>('/offers/ids', { params: f }).then((r) => r.data),
  removeMany: (ids: string[]) => http.post<{ deleted: number }>('/offers/bulk-delete', { ids }, { timeout: 60_000 }).then((r) => r.data),
  categories: () => http.get<string[]>('/offers/categories').then((r) => r.data),
  uploadImage: (file: Blob, name: string) => {
    const form = new FormData();
    form.append('file', file, name);
    return http.post<MediaInfo>('/media', form, { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 60_000 })
      .then((r) => r.data);
  },
  mediaBlob: (id: string) => http.get<Blob>(`/media/${id}`, { responseType: 'blob' }).then((r) => r.data),
};

export const templatesApi = {
  list: () => http.get<MessageTemplate[]>('/templates').then((r) => r.data),
  variables: () => http.get<TemplateVariable[]>('/templates/variables').then((r) => r.data),
  create: (name: string, body: string) => http.post<MessageTemplate>('/templates', { name, body }).then((r) => r.data),
  update: (id: string, name: string, body: string) =>
    http.put<MessageTemplate>(`/templates/${id}`, { name, body }).then((r) => r.data),
  makeDefault: (id: string) => http.post<MessageTemplate>(`/templates/${id}/default`).then((r) => r.data),
  remove: (id: string) => http.delete<void>(`/templates/${id}`),
  preview: (req: PreviewRequest) => http.post<PreviewResponse>('/templates/preview', req).then((r) => r.data),
};

export function useOffers(filters: OfferFilters) {
  return useQuery({ queryKey: offerKeys.list(filters), queryFn: () => offersApi.list(filters), placeholderData: keepPreviousData });
}

/** Quantas ofertas saíram das campanhas porque o produto acabou na loja. */
export function useUnavailableCount() {
  const filters: OfferFilters = { unavailable: true, page: 0, size: 1 };
  return useQuery({ queryKey: offerKeys.list(filters), queryFn: () => offersApi.list(filters), select: (p) => p.total, refetchInterval: 60_000 });
}

export function useCategories() {
  return useQuery({ queryKey: offerKeys.categories, queryFn: offersApi.categories, staleTime: 60_000 });
}

export function useTemplates() {
  return useQuery({ queryKey: offerKeys.templates, queryFn: templatesApi.list });
}

export function useTemplateVariables() {
  return useQuery({ queryKey: offerKeys.variables, queryFn: templatesApi.variables, staleTime: Infinity });
}

/** Pré-visualização com atraso de 350 ms para não consultar a cada tecla. */
export function usePreview(request: PreviewRequest | null) {
  const debounced = useDebouncedValue(request, 350);
  return useQuery({
    queryKey: ['templates', 'preview', debounced],
    queryFn: () => templatesApi.preview(debounced!),
    enabled: debounced !== null,
    placeholderData: keepPreviousData,
  });
}

export function useInvalidatingMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>, keys: readonly unknown[][]) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSettled: () => Promise.all(keys.map((queryKey) => client.invalidateQueries({ queryKey }))),
  });
}
