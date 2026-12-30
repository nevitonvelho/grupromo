import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { repeatLabel, type CampaignDetail, type CampaignStatus, type PublicationStatus, type ScheduleType } from '../api/campaignsApi';

export const CAMPAIGN_STATUS: Record<CampaignStatus, { label: string; color: string }> = {
  DRAFT: { label: 'Rascunho', color: 'default' },
  ACTIVE: { label: 'Ativa', color: 'processing' },
  PAUSED: { label: 'Pausada', color: 'warning' },
  COMPLETED: { label: 'Concluída', color: 'success' },
  CANCELLED: { label: 'Cancelada', color: 'default' },
};

export const PUBLICATION_STATUS: Record<PublicationStatus, { label: string; color: string }> = {
  PENDING: { label: 'Aguardando', color: 'default' },
  PROCESSING: { label: 'Enviando', color: 'processing' },
  SENT: { label: 'Enviada', color: 'success' },
  FAILED: { label: 'Falhou', color: 'error' },
  CANCELLED: { label: 'Cancelada', color: 'default' },
};

export const SCHEDULE_TYPE: Record<ScheduleType, string> = {
  NOW: 'Agora',
  ONCE: 'Uma vez',
  RECURRING: 'Recorrente',
  CLONE: 'Clonagem',
};

const rounds = (c: CampaignDetail['summary']) =>
  `Rodadas de até ${c.offersPerRun ?? 10} ofertas, com ${repeatLabel(c.repeatEveryMinutes)} de espera`;

export function scheduleSummary(c: CampaignDetail['summary']): string {
  const fmt = (v: string) => dayjs(v).format('DD/MM/YYYY HH:mm');
  if (c.scheduleType === 'CLONE') return `Acompanha ${c.sourcesCount ?? 0} grupo(s), até ${c.offersPerRun ?? 0} oferta(s) por hora`;
  if (c.status === 'DRAFT' && c.scheduleType === 'NOW') return 'Assim que for publicada';
  if (c.scheduleType === 'NOW') return `Publicação imediata (${fmt(c.startAt)})`;
  if (c.scheduleType === 'ONCE') return `Uma vez, em ${fmt(c.startAt)}`;
  if (c.status === 'DRAFT' && dayjs(c.startAt).isBefore(dayjs())) return `${rounds(c)}, a partir da publicação`;
  return `${rounds(c)}, desde ${fmt(c.startAt)}${c.endAt ? ` até ${fmt(c.endAt)}` : ''}`;
}


dayjs.extend(relativeTime);

/** "hoje às 23:50 · em 32 min", "amanhã às 08:00 · em 9 horas", "19/12 às 08:00 · em 2 dias". */
export function nextRunLabel(at: string, now = dayjs()): string {
  const d = dayjs(at);
  const day = d.isSame(now, 'day') ? 'hoje' : d.isSame(now.add(1, 'day'), 'day') ? 'amanhã' : d.format('DD/MM');
  const rel = d.isBefore(now) ? 'em instantes' : d.from(now);
  return `${day} às ${d.format('HH:mm')} · ${rel}`;
}
