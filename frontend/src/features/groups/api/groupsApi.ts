import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import type { InstanceStatus } from '@/features/whatsapp/api/whatsappApi';

export type GroupAvailability = 'AVAILABLE' | 'ADMINS_ONLY' | 'UNAVAILABLE';
export type SenderRole = 'MEMBER' | 'ADMIN' | 'SUPERADMIN';
export type GroupSyncStatus = 'NEVER' | 'RUNNING' | 'DONE' | 'FAILED';

export interface GroupSender {
  instanceId: string;
  instanceName?: string;
  phoneNumber?: string;
  instanceStatus?: InstanceStatus;
  role: SenderRole;
  status: 'ACTIVE' | 'REMOVED';
  priority: number;
  canSend: boolean;
}

export interface Group {
  id: string;
  jid: string;
  name: string;
  participantsCount?: number;
  announce: boolean;
  active: boolean;
  favorite: boolean;
  availability: GroupAvailability;
  lastSyncedAt?: string;
  senders: GroupSender[];
}

export interface GroupPage {
  items: Group[];
  total: number;
  page: number;
  size: number;
}

export interface GroupFilters {
  search?: string;
  instanceId?: string;
  favorite?: boolean;
  active?: boolean;
  page: number;
  size: number;
}

export interface InstanceSync {
  instanceId: string;
  instanceName: string;
  phoneNumber?: string;
  instanceStatus: InstanceStatus;
  syncStatus: GroupSyncStatus;
  syncStartedAt?: string;
  syncedAt?: string;
  syncError?: string;
}

export interface SyncOverview {
  instances: InstanceSync[];
  totalGroups: number;
  activeGroups: number;
}

export interface GroupChanges {
  active?: boolean;
  favorite?: boolean;
}

export const groupKeys = {
  all: ['groups'] as const,
  list: (filters: GroupFilters) => ['groups', 'list', filters] as const,
  sync: ['groups', 'sync'] as const,
};

export const groupsApi = {
  list: (filters: GroupFilters) =>
    http.get<GroupPage>('/groups', { params: filters }).then((r) => r.data),
  update: (id: string, changes: GroupChanges) => http.patch<Group>(`/groups/${id}`, changes).then((r) => r.data),
  bulkUpdate: (ids: string[], changes: GroupChanges) =>
    http.patch<{ updated: number; skipped: number }>('/groups', { ids, ...changes }).then((r) => r.data),
  syncStatus: () => http.get<SyncOverview>('/groups/sync').then((r) => r.data),
  sync: (instanceId?: string) =>
    http.post<SyncOverview>('/groups/sync', null, { params: instanceId ? { instanceId } : undefined }).then((r) => r.data),
};

export function useGroups(filters: GroupFilters) {
  return useQuery({
    queryKey: groupKeys.list(filters),
    queryFn: () => groupsApi.list(filters),
    placeholderData: keepPreviousData,
  });
}

/** Situação da sincronização; consulta a cada 3 s enquanto alguma busca estiver em andamento. */
export function useSyncOverview() {
  return useQuery({
    queryKey: groupKeys.sync,
    queryFn: groupsApi.syncStatus,
    refetchInterval: (query) =>
      query.state.data?.instances.some((i) => i.syncStatus === 'RUNNING') ? 3_000 : 30_000,
  });
}

export function useGroupMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSettled: () => client.invalidateQueries({ queryKey: groupKeys.all }),
  });
}
