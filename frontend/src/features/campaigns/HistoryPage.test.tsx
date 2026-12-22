import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import dayjs from 'dayjs';
import { groupsApi } from '@/features/groups/api/groupsApi';
import { whatsappApi } from '@/features/whatsapp/api/whatsappApi';
import { campaignsApi, type Publication } from './api/campaignsApi';
import { HistoryPage } from './HistoryPage';

const pub = (n: number, daysAgo: number): Publication => ({
  id: `p${n}`, campaignId: 'c1', campaignName: 'Natal', runNumber: 1, offerTitle: `Oferta ${n}`, groupName: 'Grupo A',
  instanceName: 'Vendas', status: 'SENT', attempts: 1, createdAt: '', updatedAt: '',
  dueAt: dayjs().subtract(daysAgo, 'day').toISOString(), sentAt: dayjs().subtract(daysAgo, 'day').toISOString(),
});

it('separa por dia sem cortar a página, conta por situação e filtra', async () => {
  vi.spyOn(campaignsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 100 });
  vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 50 });
  vi.spyOn(whatsappApi, 'list').mockResolvedValue([]);
  const load = vi.spyOn(campaignsApi, 'publications').mockResolvedValue({
    items: Array.from({ length: 20 }, (_, i) => pub(i + 1, i < 10 ? 0 : 1)), total: 47, page: 0, size: 20,
    counts: { SENT: 35, CANCELLED: 12, PENDING: 0, PROCESSING: 0, FAILED: 0 },
  });
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><HistoryPage /></App>
    </QueryClientProvider>,
  );
  expect(await screen.findByText(/^Hoje · /)).toBeInTheDocument();
  expect(screen.getByText(/^Ontem · /)).toBeInTheDocument();
  expect(screen.getByText('Oferta 1')).toBeInTheDocument();
  expect(screen.getByText('Oferta 20')).toBeInTheDocument();
  expect(screen.getByText('Todas (47)')).toBeInTheDocument();

  await userEvent.click(screen.getByText('Canceladas (12)'));
  await waitFor(() => expect(load).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'CANCELLED', page: 0 })));
  await userEvent.type(screen.getByPlaceholderText('Buscar oferta'), 'fone');
  await waitFor(() => expect(load).toHaveBeenLastCalledWith(expect.objectContaining({ search: 'fone' })));
  vi.restoreAllMocks();
});
