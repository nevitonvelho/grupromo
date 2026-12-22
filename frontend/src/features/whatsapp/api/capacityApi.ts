import { useQuery } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import type { InstanceStatus } from './whatsappApi';

export interface NumberUsage {
  id: string;
  name: string;
  status: InstanceStatus;
  sentToday: number;
  sentThisHour: number;
  /** Grupos ativos em que o número pode publicar. */
  groups: number;
  /** Grupos ativos em que é participante comum. */
  groupsNotAdmin: number;
  inCampaign: boolean;
  /** Conectado, em campanha ativa e com grupos. */
  ready: boolean;
}

export interface Capacity {
  level: 'NO_NUMBERS' | 'SHORT' | 'NO_RESERVE' | 'OK';
  maxPerHour: number;
  maxPerDay: number;
  /** Dia mais cheio dos últimos 7. */
  peakPerDay: number;
  offersPerGroup: number;
  ready: number;
  needed: number;
  recommended: number;
  activeGroups: number;
  /** Grupos que os números prontos atendem, com 1 de reserva. Ausente sem envios no período. */
  groupsFit?: number | null;
  numbers: NumberUsage[];
  groupsWithoutNumber: number;
  groupsWithoutReserve: number;
  groupsAtRisk: { id: string; name: string; onlyNumber?: string | null }[];
}

export const capacityApi = {
  get: () => http.get<Capacity>('/reports/capacity').then((r) => r.data),
};

export function useCapacity() {
  return useQuery({ queryKey: ['reports', 'capacity'], queryFn: capacityApi.get, refetchInterval: 60_000 });
}

/** Até quantos grupos `numbers` números atendem neste ritmo, usando 80% do limite e deixando 1 de reserva. */
export function groupsFor(numbers: number, offersPerGroup: number, maxPerDay: number) {
  return Math.floor((Math.max(numbers - 1, 0) * maxPerDay * 0.8) / offersPerGroup);
}

/** Por que um número não conta como apto, com o que fazer. */
export function notReadyReason(n: NumberUsage): string | undefined {
  if (n.ready) return undefined;
  if (n.status === 'RESTRICTED') return 'Restrito pelo WhatsApp';
  if (n.status !== 'CONNECTED') return 'Desconectado: reconecte';
  if (n.groups === 0) return 'Sem grupos: coloque-o nos grupos (como admin, se só admins enviam)';
  return 'Fora das campanhas ativas: inclua-o numa campanha';
}
