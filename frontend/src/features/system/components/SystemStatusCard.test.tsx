import { render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import { SystemStatusCard } from './SystemStatusCard';

function renderCard() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <SystemStatusCard />
    </QueryClientProvider>,
  );
}

describe('SystemStatusCard', () => {
  afterEach(() => vi.restoreAllMocks());

  it('mostra cada componente com seu status e alerta de degradação', async () => {
    const get = vi.spyOn(http, 'get').mockResolvedValue({
      data: {
        application: 'Grupromo',
        version: '0.1.0',
        status: 'DEGRADED',
        components: { database: 'UP', redis: 'UP', evolution: 'DOWN' },
        checkedAt: '2026-12-17T12:00:00Z',
      },
    });

    renderCard();

    expect(await screen.findByText('Banco de dados')).toBeInTheDocument();
    expect(get).toHaveBeenCalledWith('/system/status');
    expect(screen.getAllByText('Operacional')).toHaveLength(2);
    expect(screen.getByText('Indisponível')).toBeInTheDocument();
    expect(screen.getByText(/conexão com o WhatsApp está indisponível/i)).toBeInTheDocument();
  });

  it('mostra erro quando a API não responde', async () => {
    vi.spyOn(http, 'get').mockRejectedValue(new Error('network'));

    renderCard();

    expect(await screen.findByText('Não foi possível consultar a situação da plataforma')).toBeInTheDocument();
  });
});
