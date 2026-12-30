import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { campaignsApi } from '@/features/campaigns/api/campaignsApi';
import { groupsApi } from '@/features/groups/api/groupsApi';
import { whatsappApi } from '@/features/whatsapp/api/whatsappApi';
import { ReportsPage } from './ReportsPage';
import { formatRate, reportsApi, successRate, toBuckets, type PublicationReport } from './reportsApi';

const totals = { sent: 34, failed: 1, cancelled: 6, pending: 0, groupsReached: 2 };
const report: PublicationReport = {
  totals, previous: { ...totals, sent: 30 },
  days: [{ date: '2026-12-18', sent: 30, failed: 1, cancelled: 6 }, { date: '2026-12-19', sent: 4, failed: 0, cancelled: 0 }],
  hours: Array.from({ length: 24 }, (_, hour) => ({ hour, sent: hour === 22 ? 34 : 0 })),
  groups: [{ id: 'g1', name: '#10 Comparacel', sent: 20, failed: 1, cancelled: 6 }, { name: 'Antigo', sent: 14, failed: 0, cancelled: 0 }],
  campaigns: [], instances: [], offers: [],
  reasons: [{ status: 'CANCELLED', message: 'A oferta foi excluída.', count: 6 }],
};

describe('ReportsPage', () => {
  it('mostra os totais, o detalhamento e refaz a consulta ao mudar o período', async () => {
    vi.spyOn(campaignsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 100 });
    vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 50 });
    vi.spyOn(whatsappApi, 'list').mockResolvedValue([]);
    const load = vi.spyOn(reportsApi, 'publications').mockResolvedValue(report);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ReportsPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText('4 a mais que no período anterior')).toBeInTheDocument();
    expect(screen.getByText('A oferta foi excluída.')).toBeInTheDocument();
    expect(screen.getByText(/Mais envios das 22h às 23h/)).toBeInTheDocument();
    expect(within(screen.getByRole('row', { name: /Comparacel/ })).getByText('95,2%')).toBeInTheDocument();

    await userEvent.click(screen.getByText('Hoje'));
    await waitFor(() => expect(load).toHaveBeenCalledTimes(2));
    const f = load.mock.calls[1]![0];
    expect(f.from).toBe(f.to);
    vi.restoreAllMocks();
  });
});

describe('Relatórios → Grupos', () => {
  it('mostra o geral dos grupos ativos e abre um grupo', async () => {
    const day = (date: string, members: number, change?: number) => ({ date, members, change });
    vi.spyOn(reportsApi, 'groups').mockResolvedValue({
      since: '2026-12-01', days: [day('2026-12-28', 70), day('2026-12-29', 72, 2)],
      groups: [
        { id: 'a', name: 'Ofertas', members: 64, change: 4, sent: 10, days: [day('2026-12-28', 60), day('2026-12-29', 64, 4)] },
        { id: 'b', name: 'Agro', members: 8, change: -2, sent: 3, days: [day('2026-12-28', 10), day('2026-12-29', 8, -2)] },
      ],
    });
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter initialEntries={['/relatorios?aba=grupos']}><ReportsPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText('Participantes dos grupos ativos')).toBeInTheDocument();
    expect(screen.getByText('72')).toBeInTheDocument();
    expect(screen.getByText('1 de 2')).toBeInTheDocument();
    expect(within(screen.getByRole('button', { name: 'Ver gráfico de Ofertas' }).closest('tr')!).getByText('Crescendo')).toBeInTheDocument();
    expect(within(screen.getByRole('button', { name: 'Ver gráfico de Agro' }).closest('tr')!).getByText('(-20%)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Ver gráfico de Agro' }));
    expect(await screen.findByText('Participantes de Agro')).toBeInTheDocument();
    vi.restoreAllMocks();
  });
});

describe('cálculos', () => {
  it('a taxa ignora canceladas e nunca arredonda para 100% com falha', () => {
    expect(successRate({ sent: 0, failed: 0, cancelled: 5 })).toBeUndefined();
    expect(formatRate(successRate({ sent: 9999, failed: 1, cancelled: 0 }))).toBe('99,9%');
  });

  it('agrupa por semana em períodos longos, sem perder publicações', () => {
    const days = Array.from({ length: 100 }, (_, i) => ({
      date: new Date(Date.UTC(2026, 0, 1 + i)).toISOString().slice(0, 10), sent: 1, failed: 0, cancelled: 0 }));
    const buckets = toBuckets(days);
    expect(buckets).toHaveLength(15);
    expect(buckets.reduce((n, b) => n + b.sent, 0)).toBe(100);
  });
});
