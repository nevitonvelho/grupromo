import { render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { useAuthStore } from '@/features/auth/authStore';
import type { Me } from '@/features/auth/api/types';
import { campaignsApi, type CampaignSummary, type Publication } from '@/features/campaigns/api/campaignsApi';
import { offersApi } from '@/features/offers/api/offersApi';
import { reportsApi, type PublicationReport } from '@/features/reports/reportsApi';
import { capacityApi, type Capacity } from '@/features/whatsapp/api/capacityApi';
import { whatsappApi, type WhatsAppInstance } from '@/features/whatsapp/api/whatsappApi';
import { attentionItems } from './attention';
import { OverviewPage } from './OverviewPage';

const campaign = { id: 'c', name: 'Puagro', status: 'ACTIVE', nextRunAt: new Date(Date.now() + 3.6e6).toISOString(), offersCount: 34,
  targets: [{ id: 'g', name: '#10', active: true }], stats: { pending: 0, processing: 0, sent: 5, failed: 0, cancelled: 0 } } as unknown as CampaignSummary;
const instance = { id: 'i', name: 'Niuton', status: 'CONNECTED' } as WhatsAppInstance;
const capacity = { level: 'OK', maxPerHour: 30, maxPerDay: 200, ready: 2, activeGroups: 4, groupsFit: 8, groupsWithoutNumber: 0, groupsWithoutReserve: 0,
  numbers: [{ id: 'i', name: 'Niuton', status: 'CONNECTED', sentToday: 57 }] } as unknown as Capacity;

it('resume o dia, mostra o próximo envio e as últimas ofertas', async () => {
  useAuthStore.setState({ user: { name: 'Neviton Velho', tenant: { id: 't' } } as unknown as Me });
  vi.spyOn(whatsappApi, 'list').mockResolvedValue([instance]);
  vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 1 });
  vi.spyOn(capacityApi, 'get').mockResolvedValue(capacity);
  vi.spyOn(campaignsApi, 'list').mockResolvedValue({ items: [campaign, { ...campaign, id: 'p', name: 'Pausada', status: 'PAUSED' }], total: 2, page: 0, size: 100 });
  vi.spyOn(campaignsApi, 'publications').mockResolvedValue({ items: [{ id: 'x', offerTitle: 'Fone', groupName: '#10 Puagro', instanceName: 'Niuton',
    sentAt: new Date().toISOString() } as Publication], total: 1, page: 0, size: 5, counts: { PENDING: 0, PROCESSING: 0, SENT: 1, FAILED: 0, CANCELLED: 0 } });
  vi.spyOn(reportsApi, 'publications').mockResolvedValue({ days: [{ date: '2026-12-18', sent: 12, failed: 0, cancelled: 0 },
    { date: '2026-12-19', sent: 57, failed: 0, cancelled: 0 }] } as unknown as PublicationReport);
  render(<QueryClientProvider client={new QueryClient()}><MemoryRouter><OverviewPage /></MemoryRouter></QueryClientProvider>);

  expect(await screen.findByText('Tudo certo.')).toBeInTheDocument();
  expect(screen.getByText('ontem: 12')).toBeInTheDocument();
  expect(screen.getByText('1 pausada')).toBeInTheDocument();
  expect(screen.getByText('Puagro')).toBeInTheDocument();
  expect(screen.queryByText('Pausada')).not.toBeInTheDocument();
  expect(await screen.findByText('#10 Puagro · por Niuton')).toBeInTheDocument();
  vi.restoreAllMocks();
});

it('lista o que precisa de ação e ignora a pausa feita pelo cliente', () => {
  const items = attentionItems({
    instances: [{ ...instance, status: 'DISCONNECTED' }], failedToday: 2, unavailableOffers: 3, capacity: { ...capacity, level: 'NO_RESERVE' },
    campaigns: [{ ...campaign, status: 'PAUSED' }, { ...campaign, id: 'r', status: 'PAUSED', pauseReason: 'Número restringido.' }],
  });
  expect(items.map((i) => i.key)).toEqual(['i', 'r', 'unavailable', 'failed', 'capacity']);
  expect(items[2]?.text).toBe('3 ofertas saíram das campanhas: produto indisponível na loja.');
  expect(attentionItems({ failedToday: 0 })).toEqual([]);
});
