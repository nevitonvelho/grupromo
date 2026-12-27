import type { CampaignSummary } from '@/features/campaigns/api/campaignsApi';
import type { Capacity } from '@/features/whatsapp/api/capacityApi';
import type { WhatsAppInstance } from '@/features/whatsapp/api/whatsappApi';

export interface AttentionItem {
  key: string;
  level: 'error' | 'warning';
  text: string;
  action: string;
  to: string;
}

interface Input {
  instances?: WhatsAppInstance[];
  capacity?: Capacity;
  /** Campanhas com próxima execução (ativas e pausadas). */
  campaigns?: CampaignSummary[];
  failedToday: number;
  /** Ofertas que saíram das campanhas porque o produto acabou na loja. */
  unavailableOffers?: number;
}

const count = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/** O que pede uma ação do cliente, do mais grave ao menos grave. */
export function attentionItems({ instances = [], capacity, campaigns = [], failedToday, unavailableOffers = 0 }: Input): AttentionItem[] {
  const items: AttentionItem[] = [];
  for (const i of instances) {
    if (i.status === 'RESTRICTED') {
      items.push({ key: i.id, level: 'error', text: `O WhatsApp restringiu o número ${i.name}.`, action: 'Ver número', to: '/whatsapp' });
    } else if (i.status === 'DISCONNECTED') {
      items.push({ key: i.id, level: 'error', text: `O número ${i.name} está desconectado.`, action: 'Reconectar', to: '/whatsapp' });
    }
  }
  // Pausa automática (com motivo); a feita pelo cliente foi escolha dele.
  for (const c of campaigns.filter((x) => x.status === 'PAUSED' && x.pauseReason)) {
    items.push({ key: c.id, level: 'error', text: `A campanha ${c.name} foi pausada. ${c.pauseReason}`, action: 'Ver campanha', to: '/campanhas' });
  }
  if (unavailableOffers > 0) {
    items.push({ key: 'unavailable', level: 'warning', action: 'Ver ofertas', to: '/ofertas?situacao=indisponiveis',
      text: `${count(unavailableOffers, 'oferta saiu', 'ofertas saíram')} das campanhas: produto indisponível na loja.` });
  }
  if (failedToday > 0) {
    items.push({ key: 'failed', level: 'warning', text: `${count(failedToday, 'publicação falhou', 'publicações falharam')} hoje.`,
      action: 'Ver histórico', to: '/historico' });
  }
  if (capacity?.level === 'SHORT') {
    items.push({ key: 'capacity', level: 'warning', text: 'Faltam números para o seu movimento.', action: 'Ver capacidade', to: '/whatsapp' });
  } else if (capacity?.level === 'NO_RESERVE') {
    items.push({ key: 'capacity', level: 'warning', text: 'Você está sem número reserva: se um cair, parte dos envios para.',
      action: 'Ver capacidade', to: '/whatsapp' });
  } else if (capacity?.level === 'OK' && capacity.groupsWithoutNumber + capacity.groupsWithoutReserve > 0) {
    const n = capacity.groupsWithoutNumber + capacity.groupsWithoutReserve;
    items.push({ key: 'groups', level: 'warning', text: `${count(n, 'grupo está', 'grupos estão')} sem número reserva.`,
      action: 'Ver grupos', to: '/whatsapp' });
  }
  return items;
}
