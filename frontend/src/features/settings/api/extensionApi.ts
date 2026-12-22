import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

/** Uma extensão do navegador conectada à conta do usuário. */
export interface ExtensionSession {
  id: string;
  device: string;
  createdAt: string;
  lastUsedAt?: string;
  expiresAt: string;
}

const key = ['extension-sessions'] as const;

export const extensionApi = {
  list: () => http.get<ExtensionSession[]>('/extension/sessions').then((r) => r.data),
  revoke: (id: string) => http.delete<void>(`/extension/sessions/${id}`),
};

export function useExtensionSessions() {
  return useQuery({ queryKey: key, queryFn: extensionApi.list });
}

export function useRevokeExtension() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: extensionApi.revoke,
    onSettled: () => client.invalidateQueries({ queryKey: key }),
  });
}
