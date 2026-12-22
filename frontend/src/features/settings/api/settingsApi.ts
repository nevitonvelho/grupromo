import type { CSSProperties } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

export type ImageFormat = 'SQUARE_FIT' | 'SQUARE_CROP' | 'ORIGINAL';

export const IMAGE_FORMAT: Record<ImageFormat, string> = {
  SQUARE_FIT: 'Quadrada com fundo branco',
  SQUARE_CROP: 'Quadrada cortada',
  ORIGINAL: 'Original da loja',
};

export interface TenantSettings {
  imageFormat: ImageFormat;
}

const key = ['tenant-settings'] as const;

export const settingsApi = {
  get: () => http.get<TenantSettings>('/settings').then((r) => r.data),
  update: (settings: TenantSettings) => http.put<TenantSettings>('/settings', settings).then((r) => r.data),
};

export function useTenantSettings() {
  return useQuery({ queryKey: key, queryFn: settingsApi.get });
}

export function useUpdateTenantSettings() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: settingsApi.update,
    onSuccess: (saved) => client.setQueryData(key, saved),
  });
}

/** Reproduz na tela como o servidor prepara a imagem para o envio. */
export function imageFormatStyle(format: ImageFormat = 'SQUARE_FIT'): CSSProperties {
  const base: CSSProperties = { width: '100%', display: 'block' };
  if (format === 'ORIGINAL') return base;
  return { ...base, aspectRatio: '1', objectFit: format === 'SQUARE_FIT' ? 'contain' : 'cover', background: '#FFFFFF' };
}
