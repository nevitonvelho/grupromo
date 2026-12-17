import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

export type InstanceStatus = 'PENDING' | 'CONNECTING' | 'CONNECTED' | 'DISCONNECTED' | 'RESTRICTED';

export interface WhatsAppInstance {
  id: string;
  name: string;
  status: InstanceStatus;
  statusReason?: string;
  phoneNumber?: string;
  profileName?: string;
  connectedAt?: string;
  lastStatusAt?: string;
  createdAt: string;
}

export interface ConnectResponse {
  status: InstanceStatus;
  qrCode?: string;
  pairingCode?: string;
  expiresInSeconds: number;
}

const base = '/whatsapp/instances';

export const whatsappKeys = {
  all: ['whatsapp', 'instances'] as const,
};

export const whatsappApi = {
  list: () => http.get<WhatsAppInstance[]>(base).then((r) => r.data),
  create: (name: string) => http.post<WhatsAppInstance>(base, { name }).then((r) => r.data),
  rename: (id: string, name: string) => http.put<WhatsAppInstance>(`${base}/${id}`, { name }).then((r) => r.data),
  connect: (id: string) => http.post<ConnectResponse>(`${base}/${id}/connect`).then((r) => r.data),
  sync: (id: string) => http.post<WhatsAppInstance>(`${base}/${id}/sync`).then((r) => r.data),
  disconnect: (id: string) => http.post<WhatsAppInstance>(`${base}/${id}/disconnect`).then((r) => r.data),
  remove: (id: string) => http.delete<void>(`${base}/${id}`),
};

export function useInstances() {
  return useQuery({ queryKey: whatsappKeys.all, queryFn: whatsappApi.list, refetchInterval: 15_000 });
}

/** Mutação que, ao concluir, atualiza a lista de números. */
export function useInstanceMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSettled: () => client.invalidateQueries({ queryKey: whatsappKeys.all }),
  });
}

/** Formata 5511999998888 → +55 (11) 99999-8888. */
export function formatPhone(phone?: string): string | undefined {
  if (!phone) return undefined;
  const m = phone.match(/^55(\d{2})(\d{4,5})(\d{4})$/);
  return m ? `+55 (${m[1]}) ${m[2]}-${m[3]}` : `+${phone}`;
}
