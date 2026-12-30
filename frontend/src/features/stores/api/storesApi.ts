import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

/** Lojas com integração. O Mercado Livre usa o login enviado pela extensão e só confere preços, sem busca. */
export type StoreId = 'AMAZON' | 'SHOPEE' | 'MERCADO_LIVRE';

export interface StoreIntegration {
  marketplace: StoreId;
  label: string;
  connected: boolean;
  /** Só para administradores. A chave secreta nunca é devolvida. */
  credentialId?: string;
  credentialVersion?: string;
  partnerTag?: string;
  lastError?: string;
  verifiedAt?: string;
}

export interface ConnectInput {
  credentialId: string;
  /** Vazio mantém a chave salva. */
  secret?: string;
  credentialVersion?: string;
  partnerTag?: string;
}

export interface StoreProduct {
  key: string;
  title: string;
  price?: number;
  originalPrice?: number;
  discountPercent?: number;
  priceNote?: string;
  available: boolean;
  imageUrl?: string;
  pageUrl: string;
  affiliateUrl: string;
  seller?: string;
  commissionPercent?: number;
}

export interface StorePage {
  items: StoreProduct[];
  page: number;
  hasNext: boolean;
}

/** Oferta preparada a partir do produto; só é cadastrada quando o usuário salva o formulário. */
export interface ImportedOffer {
  title: string;
  promoPrice?: number;
  originalPrice?: number;
  productUrl: string;
  marketplace: StoreId;
  imageId?: string;
  sourceKey: string;
  sourceUrl: string;
  priceNote?: string;
  alreadyRegistered: boolean;
}

const key = ['integrations'] as const;
/** A loja pode demorar; o backend desiste antes disso. */
const timeout = 45_000;

export const storesApi = {
  list: () => http.get<StoreIntegration[]>('/integrations').then((r) => r.data),
  connect: (store: StoreId, input: ConnectInput) =>
    http.put<StoreIntegration>(`/integrations/${store}`, input, { timeout }).then((r) => r.data),
  test: (store: StoreId) => http.post<StoreIntegration>(`/integrations/${store}/test`, null, { timeout }).then((r) => r.data),
  disconnect: (store: StoreId) => http.delete<void>(`/integrations/${store}`),
  search: (store: StoreId, q: string, page: number) =>
    http.get<StorePage>(`/integrations/${store}/products`, { params: { q, page }, timeout }).then((r) => r.data),
  importProduct: (store: StoreId, productKey: string) =>
    http.post<ImportedOffer>(`/integrations/${store}/products/import`, { key: productKey }, { timeout }).then((r) => r.data),
};

export function useStores() {
  return useQuery({ queryKey: key, queryFn: storesApi.list });
}

export function useStoreMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({ mutationFn: fn, onSettled: () => client.invalidateQueries({ queryKey: key }) });
}

/** Cada consulta gasta o limite da conta na loja: sem repetição automática nem nova busca ao focar a janela. */
export function useStoreSearch(store: StoreId | undefined, q: string) {
  return useInfiniteQuery({
    queryKey: ['store-products', store, q],
    queryFn: ({ pageParam }) => storesApi.search(store!, q, pageParam),
    initialPageParam: 1,
    getNextPageParam: (last) => (last.hasNext && last.page < 10 ? last.page + 1 : undefined),
    enabled: Boolean(store && q),
    retry: false,
    refetchOnWindowFocus: false,
    staleTime: 5 * 60_000,
  });
}
