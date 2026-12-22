import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

export type NumberPosition = 'PREFIX' | 'SUFFIX';

/** Nome do grupo de número {@code seq} (mesma regra do backend: mínimo de 2 dígitos). */
export function groupName(name: string, position: NumberPosition, seq: number): string {
  const number = `#${String(seq).padStart(2, '0')}`;
  return position === 'PREFIX' ? `${number} ${name}` : `${name} ${number}`;
}

export type GroupSetting = 'NAME' | 'DESCRIPTION' | 'PICTURE' | 'ONLY_ADMINS' | 'ONLY_ADMINS_EDIT' | 'MEMBERS_INVITE';

export const GROUP_SETTING: Record<GroupSetting, string> = {
  NAME: 'Nome e numeração',
  DESCRIPTION: 'Descrição',
  PICTURE: 'Foto',
  ONLY_ADMINS: 'Só administradores enviam',
  ONLY_ADMINS_EDIT: 'Só administradores editam os dados',
  MEMBERS_INVITE: 'Quem pode convidar',
};

export type LinkGroupState = 'PREPARED' | 'CURRENT' | 'FULL';

export interface LinkGroupRef {
  id: string;
  name: string;
  seq?: number;
  state?: LinkGroupState;
  participantsCount?: number;
  inviteUrl?: string;
  /** Configurações ainda sendo aplicadas no WhatsApp pelo worker. */
  pendingSettings: GroupSetting[];
  settingsError?: string;
}

export interface GroupLink {
  id: string;
  name: string;
  slug: string;
  publicUrl: string;
  instanceId?: string;
  instanceName?: string;
  maxParticipants: number;
  prepareAt: number;
  switchAt: number;
  description?: string;
  onlyAdmins: boolean;
  onlyAdminsEdit: boolean;
  /** Qualquer participante adiciona pessoas e compartilha o convite. */
  membersInvite: boolean;
  imageId?: string;
  extraPhones: string[];
  participantInstanceIds: string[];
  promoteParticipants: boolean;
  numberPosition: NumberPosition;
  startSeq: number;
  enabled: boolean;
  clicks: number;
  lastError?: string;
  lastErrorAt?: string;
  checkedAt?: string;
  current?: LinkGroupRef;
  groupsCount: number;
  nextSeq: number;
  createdAt: string;
}

export interface GroupLinkDetail {
  link: GroupLink;
  groups: LinkGroupRef[];
}

export interface GroupLinkInput {
  name: string;
  slug?: string;
  instanceId: string;
  maxParticipants: number;
  prepareAt: number;
  switchAt: number;
  description?: string;
  onlyAdmins: boolean;
  onlyAdminsEdit: boolean;
  /** Qualquer participante adiciona pessoas e compartilha o convite. */
  membersInvite: boolean;
  imageId?: string;
  extraPhones: string[];
  participantInstanceIds: string[];
  promoteParticipants: boolean;
  numberPosition: NumberPosition;
  startSeq: number;
  existingGroupId?: string;
  /** Na edição: configurações a aplicar também aos grupos já criados. */
  applyToExisting?: GroupSetting[];
}

export const groupLinkKeys = {
  all: ['group-links'] as const,
  detail: (id: string) => ['group-links', id] as const,
};

export const groupLinksApi = {
  list: () => http.get<GroupLink[]>('/group-links').then((r) => r.data),
  get: (id: string) => http.get<GroupLinkDetail>(`/group-links/${id}`).then((r) => r.data),
  // Criar pode levar alguns segundos: o primeiro grupo é criado no WhatsApp.
  create: (input: GroupLinkInput) => http.post<GroupLinkDetail>('/group-links', input, { timeout: 120_000 }).then((r) => r.data),
  update: (id: string, input: GroupLinkInput) => http.put<GroupLinkDetail>(`/group-links/${id}`, input).then((r) => r.data),
  setEnabled: (id: string, enabled: boolean) =>
    http.patch<GroupLinkDetail>(`/group-links/${id}`, { enabled }).then((r) => r.data),
  remove: (id: string) => http.delete<void>(`/group-links/${id}`),
};

/** Atualiza a cada 30 s (a quantidade de participantes muda com o tempo). */
export function useGroupLinks() {
  return useQuery({ queryKey: groupLinkKeys.all, queryFn: groupLinksApi.list, refetchInterval: 30_000 });
}

export function useGroupLink(id?: string) {
  return useQuery({ queryKey: groupLinkKeys.detail(id ?? ''), queryFn: () => groupLinksApi.get(id!), enabled: Boolean(id),
    // Acompanha as alterações, feitas aos poucos em segundo plano.
    refetchInterval: (q) => (q.state.data?.groups.some((g) => g.pendingSettings.length > 0) ? 5_000 : false) });
}

export function useGroupLinkMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSettled: () => Promise.all([
      client.invalidateQueries({ queryKey: groupLinkKeys.all }),
      client.invalidateQueries({ queryKey: ['groups'] }),
    ]),
  });
}

export const LINK_STATE: Record<LinkGroupState, { label: string; color: string }> = {
  CURRENT: { label: 'Recebendo pessoas', color: 'success' },
  PREPARED: { label: 'Preparado', color: 'processing' },
  FULL: { label: 'Cheio', color: 'default' },
};
