import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import type { InstanceStatus } from '@/features/whatsapp/api/whatsappApi';

export type CampaignStatus = 'DRAFT' | 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'CANCELLED';
/** CLONE: sem horário, publica o que aparece nos grupos acompanhados. */
export type ScheduleType = 'NOW' | 'ONCE' | 'RECURRING' | 'CLONE';
export type PublicationStatus = 'PENDING' | 'PROCESSING' | 'SENT' | 'FAILED' | 'CANCELLED';
export type CampaignView = 'ALL' | 'SCHEDULED';

export interface CampaignStats {
  pending: number;
  processing: number;
  sent: number;
  failed: number;
  cancelled: number;
}

export interface CampaignSummary {
  id: string;
  name: string;
  status: CampaignStatus;
  pauseReason?: string;
  scheduleType: ScheduleType;
  startAt: string;
  repeatEveryMinutes?: number;
  endAt?: string;
  windowStart?: string;
  windowEnd?: string;
  intervalSeconds: number;
  nextRunAt?: string;
  lastRunAt?: string;
  runCount: number;
  offersCount: number;
  groupsCount: number;
  linksCount: number;
  instancesCount: number;
  stats: CampaignStats;
  editable: boolean;
  /** Ainda vai executar e aceita ofertas novas (a extensão inclui ofertas nela). */
  acceptsOffers: boolean;
  createdAt: string;
  /** Grupos que recebem a campanha, sem repetição (diretos e vindos dos links). */
  targets: CampaignTarget[];
  /** Recorrentes: ofertas por rodada, incluindo as fixadas. Clonagem: máximo por hora. */
  offersPerRun?: number;
  /** Grupos acompanhados (clonagem). */
  sourcesCount?: number;
  pinnedCount: number;
  /** Fixadas por rodada (em rodízio) e a cada quantas rodadas aparecem. */
  pinnedPerRun: number;
  pinnedEveryRuns: number;
  /** Sortido: espalha produtos parecidos e ofertas da mesma loja. */
  mixOffers: boolean;
}

export interface CampaignTarget {
  id: string;
  name: string;
  participantsCount?: number;
  active: boolean;
  /** Escolhido diretamente (além de poder vir de um link). */
  direct: boolean;
  links: string[];
}

export interface NamedRef {
  id: string;
  name: string;
}

export interface OfferRef extends NamedRef {
  imageId?: string;
  /** Ligada a um produto da loja pela extensão (o preço pode ser conferido). */
  linked: boolean;
  /** Desativada não é publicada e impede salvar a campanha até ser retirada. */
  active: boolean;
  /** Por que saiu sozinha: o produto acabou na loja. */
  unavailableReason?: string;
  /** Repete em rodízio nas rodadas. */
  pinned: boolean;
  /** Último envio por esta campanha. */
  lastSentAt?: string;
  priceCheckedAt?: string;
}

export interface InstanceRef extends NamedRef {
  phoneNumber?: string;
  status: InstanceStatus;
}

export interface CampaignDetail {
  summary: CampaignSummary;
  templateId?: string;
  messageBody: string;
  offers: OfferRef[];
  groups: NamedRef[];
  links: NamedRef[];
  instances: InstanceRef[];
  /** Grupos acompanhados (clonagem). */
  sources?: NamedRef[];
  /** Ofertas da rodada atual ou da próxima, na ordem de envio. */
  upcomingOfferIds: string[];
}

export interface CampaignPage {
  items: CampaignSummary[];
  total: number;
  page: number;
  size: number;
}

export interface CampaignInput {
  name: string;
  offerIds: string[];
  groupIds: string[];
  linkIds: string[];
  sourceGroupIds?: string[];
  instanceIds: string[];
  templateId?: string;
  messageBody: string;
  scheduleType: ScheduleType;
  startAt?: string;
  repeatEveryMinutes?: number;
  endAt?: string;
  windowStart?: string;
  windowEnd?: string;
  intervalSeconds: number;
  offersPerRun?: number;
  pinnedOfferIds?: string[];
  pinnedPerRun?: number;
  pinnedEveryRuns?: number;
  mixOffers?: boolean;
  /** Salva sem publicar (aceita a campanha incompleta). */
  draft?: boolean;
}

export interface Publication {
  id: string;
  campaignId: string;
  campaignName?: string;
  runNumber: number;
  offerId?: string;
  offerTitle: string;
  offerImageId?: string;
  groupId?: string;
  groupName: string;
  instanceId?: string;
  instanceName?: string;
  status: PublicationStatus;
  dueAt: string;
  sentAt?: string;
  attempts: number;
  errorMessage?: string;
  createdAt: string;
  updatedAt: string;
}

export interface PublicationPage {
  items: Publication[];
  total: number;
  page: number;
  size: number;
  /** Totais por situação com os mesmos filtros, exceto o de situação. */
  counts: Record<PublicationStatus, number>;
}

export interface PublicationFilters {
  campaignId?: string;
  status?: PublicationStatus;
  instanceId?: string;
  groupId?: string;
  /** Parte do nome da oferta. */
  search?: string;
  from?: string;
  to?: string;
  page: number;
  size: number;
}

export interface CampaignFilters {
  view: CampaignView;
  status?: CampaignStatus;
  search?: string;
  page: number;
  size: number;
}

export interface PublishingLimits {
  minIntervalSeconds: number;
  maxPerHour: number;
  maxPerDay: number;
  repeatGuardHours: number;
  maxAttempts: number;
  zone: string;
}

export const campaignKeys = {
  all: ['campaigns'] as const,
  list: (f: CampaignFilters) => ['campaigns', 'list', f] as const,
  detail: (id: string) => ['campaigns', 'detail', id] as const,
  limits: ['campaigns', 'limits'] as const,
  publications: ['publications'] as const,
  publicationList: (f: PublicationFilters) => ['publications', 'list', f] as const,
};

export const campaignsApi = {
  list: (f: CampaignFilters) => http.get<CampaignPage>('/campaigns', { params: f }).then((r) => r.data),
  get: (id: string) => http.get<CampaignDetail>(`/campaigns/${id}`).then((r) => r.data),
  limits: () => http.get<PublishingLimits>('/campaigns/limits').then((r) => r.data),
  create: (input: CampaignInput) => http.post<CampaignDetail>('/campaigns', input).then((r) => r.data),
  update: (id: string, input: CampaignInput) => http.put<CampaignDetail>(`/campaigns/${id}`, input).then((r) => r.data),
  deleteDraft: (id: string) => http.delete<void>(`/campaigns/${id}`),
  pause: (id: string) => http.post<CampaignDetail>(`/campaigns/${id}/pause`).then((r) => r.data),
  resume: (id: string) => http.post<CampaignDetail>(`/campaigns/${id}/resume`).then((r) => r.data),
  cancel: (id: string) => http.post<CampaignDetail>(`/campaigns/${id}/cancel`).then((r) => r.data),
  publications: (f: PublicationFilters) =>
    http.get<PublicationPage>('/publications', { params: f }).then((r) => r.data),
  cancelPublication: (id: string) => http.post<Publication>(`/publications/${id}/cancel`).then((r) => r.data),
};

/** Atualiza a cada 10 s enquanto houver campanhas em andamento na tela. */
export function useCampaigns(filters: CampaignFilters) {
  return useQuery({
    queryKey: campaignKeys.list(filters),
    queryFn: () => campaignsApi.list(filters),
    placeholderData: keepPreviousData,
    refetchInterval: (q) => (q.state.data?.items.some((c) => c.status === 'ACTIVE') ? 10_000 : false),
  });
}

export function useCampaign(id?: string) {
  return useQuery({
    queryKey: campaignKeys.detail(id ?? ''),
    queryFn: () => campaignsApi.get(id!),
    enabled: Boolean(id),
    refetchInterval: (q) => (q.state.data?.summary.status === 'ACTIVE' ? 10_000 : false),
  });
}

export function usePublishingLimits() {
  return useQuery({ queryKey: campaignKeys.limits, queryFn: campaignsApi.limits, staleTime: Infinity });
}

export function usePublications(filters: PublicationFilters, live = true) {
  return useQuery({
    queryKey: campaignKeys.publicationList(filters),
    queryFn: () => campaignsApi.publications(filters),
    placeholderData: keepPreviousData,
    refetchInterval: (q) => (live && q.state.data?.items.some((p) => p.status === 'PENDING' || p.status === 'PROCESSING')
      ? 10_000 : false),
  });
}

/** Mutação que atualiza campanhas e publicações ao concluir. */
export function useCampaignMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSettled: () => Promise.all([
      client.invalidateQueries({ queryKey: campaignKeys.all }),
      client.invalidateQueries({ queryKey: campaignKeys.publications }),
    ]),
  });
}

export const REPEAT_OPTIONS = [
  { value: 30, label: '30 minutos' },
  { value: 60, label: '1 hora' },
  { value: 120, label: '2 horas' },
  { value: 180, label: '3 horas' },
  { value: 240, label: '4 horas' },
  { value: 360, label: '6 horas' },
  { value: 480, label: '8 horas' },
  { value: 720, label: '12 horas' },
  { value: 1440, label: '1 dia' },
  { value: 2880, label: '2 dias' },
  { value: 10080, label: '1 semana' },
];

export function repeatLabel(minutes?: number): string {
  if (!minutes) return '';
  const known = REPEAT_OPTIONS.find((o) => o.value === minutes);
  if (known) return known.label;
  return minutes % 60 === 0 ? `${minutes / 60} horas` : `${minutes} minutos`;
}

/**
 * Estimativa da duração de uma execução: as mensagens são divididas entre os números e cada
 * número espera o intervalo (com até +50% aleatório) entre mensagens, respeitando o limite por hora.
 */
export function estimateRun(messages: number, numbers: number, intervalSeconds: number, limits?: PublishingLimits) {
  const perNumber = Math.ceil(messages / Math.max(numbers, 1));
  const interval = Math.max(intervalSeconds, limits?.minIntervalSeconds ?? 0) * 1.25;
  let seconds = Math.max(perNumber - 1, 0) * interval;
  if (limits && perNumber > limits.maxPerHour) {
    seconds = Math.max(seconds, Math.floor((perNumber - 1) / limits.maxPerHour) * 3600);
  }
  return { perNumber, seconds, exceedsDaily: limits ? perNumber > limits.maxPerDay : false };
}

/** Como uma rodada com fixadas se divide: as fixadas nunca ocupam a rodada inteira enquanto houver fila. */
export function splitRound(total: number, pinned: number, perRun: number, pinnedPerRun: number) {
  const queue = total - pinned;
  const fixed = Math.min(pinned, pinnedPerRun, queue > 0 && perRun > 1 ? perRun - 1 : perRun);
  return { fixed, fresh: Math.min(perRun - fixed, queue) };
}

/** Ofertas publicadas em cada execução: todas, ou até `perRun` nas recorrentes. */
export function offersPerRound(total: number, pinned: number, perRun: number | undefined, pinnedPerRun: number): number {
  if (!perRun) return total;
  const { fixed, fresh } = splitRound(total, pinned, perRun, pinnedPerRun);
  return fixed + fresh;
}

/** Publicações por execução de uma campanha salva. */
export function messagesPerRun(c: CampaignSummary): number {
  return offersPerRound(c.offersCount, c.pinnedCount, c.offersPerRun, c.pinnedPerRun) * c.targets.filter((t) => t.active).length;
}

/**
 * Máximo recomendado de ofertas por rodada: o que um número envia em uma hora. Não somamos os números
 * porque nem todos participam de todos os grupos.
 */
export function recommendedPerRound(groups: number, limits?: PublishingLimits): number {
  return Math.min(100, Math.max(1, Math.floor((limits?.maxPerHour ?? 30) / Math.max(groups, 1))));
}

export function formatDuration(seconds: number): string {
  if (seconds < 60) return 'menos de 1 minuto';
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m ? `${h} h ${m} min` : `${h} h`;
}

/**
 * Próximas execuções de uma campanha entre `from` e `to`, estimadas com as regras do worker:
 * espera `repeatEveryMinutes` depois de cada rodada, pula para a abertura da janela quando cai fora dela e para
 * no término. Limitada a `max` ocorrências (recorrências curtas geram muitas por dia).
 */
export function upcomingRuns(c: CampaignSummary, from: Date, to: Date, max = 2000): Date[] {
  if (!c.nextRunAt) return [];
  const runs: Date[] = [];
  const end = c.endAt ? new Date(c.endAt) : undefined;
  const step = (c.repeatEveryMinutes ?? 0) * 60_000;
  // A espera conta a partir do fim da rodada.
  const round = estimateRun(messagesPerRun(c), c.instancesCount, c.intervalSeconds).seconds * 1000;
  let next = nextOpening(new Date(c.nextRunAt), c.windowStart, c.windowEnd);
  while (next <= to && (!end || next <= end) && runs.length < max) {
    if (next >= from) runs.push(next);
    if (c.scheduleType !== 'RECURRING' || step <= 0) break;
    next = nextOpening(new Date(next.getTime() + round + step), c.windowStart, c.windowEnd);
  }
  return runs;
}

const minutesOf = (hhmm: string) => Number(hhmm.slice(0, 2)) * 60 + Number(hhmm.slice(3, 5));

function nextOpening(at: Date, start?: string, end?: string): Date {
  if (!start || !end) return at;
  const s = minutesOf(start);
  const e = minutesOf(end);
  const t = at.getHours() * 60 + at.getMinutes();
  const open = s < e ? t >= s && t < e : t >= s || t < e;
  if (open) return at;
  const opening = new Date(at);
  opening.setHours(Math.floor(s / 60), s % 60, 0, 0);
  if (opening <= at) opening.setDate(opening.getDate() + 1);
  return opening;
}
