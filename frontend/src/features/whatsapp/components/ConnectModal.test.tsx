import { act, render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { whatsappApi, type WhatsAppInstance } from '../api/whatsappApi';
import { ConnectModal } from './ConnectModal';

const instance: WhatsAppInstance = { id: 'i1', name: 'Vendas', status: 'PENDING', createdAt: '2026-12-17T00:00:00Z' };

describe('ConnectModal', () => {
  beforeEach(() => vi.useFakeTimers({ shouldAdvanceTime: true }));
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('exibe o QR Code e detecta quando o celular conecta', async () => {
    vi.spyOn(whatsappApi, 'connect').mockResolvedValue({
      status: 'CONNECTING', qrCode: 'data:image/png;base64,QQ==', expiresInSeconds: 40,
    });
    const sync = vi.spyOn(whatsappApi, 'sync')
      .mockResolvedValueOnce({ ...instance, status: 'CONNECTING' })
      .mockResolvedValue({ ...instance, status: 'CONNECTED', phoneNumber: '5511999998888' });

    render(
      <QueryClientProvider client={new QueryClient()}>
        <ConnectModal instance={instance} onClose={() => {}} />
      </QueryClientProvider>,
    );

    const img = await screen.findByAltText('QR Code para conectar o WhatsApp');
    expect(img).toHaveAttribute('src', 'data:image/png;base64,QQ==');
    expect(screen.getByText('Toque em Conectar um aparelho')).toBeInTheDocument();

    await act(async () => { await vi.advanceTimersByTimeAsync(6500); });

    expect(await screen.findByText('WhatsApp conectado!')).toBeInTheDocument();
    expect(screen.getByText(/\+55 \(11\) 99999-8888/)).toBeInTheDocument();
    expect(sync).toHaveBeenCalledWith('i1');
  });

  it('mostra erro com opção de tentar novamente quando o serviço falha', async () => {
    vi.spyOn(whatsappApi, 'connect').mockRejectedValue(new Error('down'));
    vi.spyOn(whatsappApi, 'sync').mockResolvedValue(instance);
    render(
      <QueryClientProvider client={new QueryClient()}>
        <ConnectModal instance={instance} onClose={() => {}} />
      </QueryClientProvider>,
    );
    expect(await screen.findByText('Não foi possível gerar o QR Code')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Tentar novamente/ })).toBeInTheDocument();
  });
});
