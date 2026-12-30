import { keepPreviousData, useQuery } from '@tanstack/react-query';
import dayjs from 'dayjs';
import { http } from '@/shared/api/http';

export interface ReportCounts {
  sent: number;
  failed: number;
  cancelled: number;
}

export interface ReportTotals extends ReportCounts {
  pending: number;
  groupsReached: number;
}

export interface ReportDay extends ReportCounts {
  date: string;
}

export interface ReportRow extends ReportCounts {
  /** Ausente quando o item foi excluído. */
  id?: string;
  name: string;
}

export interface PublicationReport {
  totals: ReportTotals;
  /** Mesmo número de dias imediatamente antes do período. */
  previous: ReportTotals;
  days: ReportDay[];
  hours: { hour: number; sent: number }[];
  campaigns: ReportRow[];
  groups: ReportRow[];
  instances: ReportRow[];
  offers: ReportRow[];
  reasons: { status: 'FAILED' | 'CANCELLED'; message: string; count: number }[];
}

export interface ReportFilters {
  /** Dias inclusivos (AAAA-MM-DD). */
  from: string;
  to: string;
  campaignId?: string;
  instanceId?: string;
  groupId?: string;
}

export interface MemberDay {
  date: string;
  /** Ausente antes do primeiro registro. */
  members?: number;
  /** Entradas menos saídas; ausente sem dia anterior para comparar. */
  change?: number;
}

export interface GroupGrowth {
  id: string;
  name: string;
  members?: number;
  change?: number;
  sent: number;
  days: MemberDay[];
}

export interface GrowthReport {
  /** Primeiro dia com registro. */
  since?: string;
  days: MemberDay[];
  groups: GroupGrowth[];
}

export const reportsApi = {
  groups: (from: string, to: string) => http.get<GrowthReport>('/reports/groups', { params: { from, to } }).then((r) => r.data),
  publications: (f: ReportFilters) =>
    http.get<PublicationReport>('/reports/publications', { params: f }).then((r) => r.data),
};

export function usePublicationReport(filters: ReportFilters) {
  return useQuery({
    queryKey: ['reports', 'publications', filters],
    queryFn: () => reportsApi.publications(filters),
    placeholderData: keepPreviousData,
    refetchInterval: 60_000,
  });
}

/** Saldo com sinal: +4, -2, 0. */
export const signed = (n: number) => `${n > 0 ? '+' : ''}${n.toLocaleString('pt-BR')}`;

export function useGroupGrowth(from: string, to: string) {
  return useQuery({
    queryKey: ['reports', 'groups', from, to],
    queryFn: () => reportsApi.groups(from, to),
    placeholderData: keepPreviousData,
    refetchInterval: 60_000,
  });
}

/** Percentual de envios que deram certo; canceladas não são tentativas de envio. */
export function successRate({ sent, failed }: ReportCounts): number | undefined {
  return sent + failed === 0 ? undefined : (sent / (sent + failed)) * 100;
}

export function formatRate(rate?: number): string {
  // Arredonda para baixo: com alguma falha, nunca mostra 100%.
  return rate === undefined ? '—' : `${(Math.floor(rate * 10) / 10).toLocaleString('pt-BR')}%`;
}

export interface ReportBucket extends ReportCounts {
  label: string;
  title: string;
}

/** Colunas do gráfico: por dia; em períodos longos, a cada 7 dias. */
export function toBuckets(days: ReportDay[]): ReportBucket[] {
  const size = days.length > 92 ? 7 : 1;
  const buckets: ReportBucket[] = [];
  for (let i = 0; i < days.length; i += size) {
    const part = days.slice(i, i + size);
    const first = dayjs(part[0]!.date);
    const last = dayjs(part[part.length - 1]!.date);
    buckets.push({
      label: first.format('DD/MM'),
      title: part.length === 1 ? first.format('dddd, DD/MM/YYYY') : `${first.format('DD/MM/YYYY')} a ${last.format('DD/MM/YYYY')}`,
      sent: part.reduce((n, d) => n + d.sent, 0),
      failed: part.reduce((n, d) => n + d.failed, 0),
      cancelled: part.reduce((n, d) => n + d.cancelled, 0),
    });
  }
  return buckets;
}
