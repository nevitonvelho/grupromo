import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { extensionApi } from '../api/extensionApi';
import { ExtensionTab } from './ExtensionTab';

function renderTab() {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><ExtensionTab /></App>
    </QueryClientProvider>,
  );
}

describe('ExtensionTab', () => {
  it('lista os navegadores conectados e desconecta após confirmar', async () => {
    vi.spyOn(extensionApi, 'list').mockResolvedValue([
      { id: 's1', device: 'Chrome · Linux', createdAt: '2026-12-01T10:00:00Z', expiresAt: '2027-01-01T10:00:00Z' },
    ]);
    const revoke = vi.spyOn(extensionApi, 'revoke').mockResolvedValue(undefined as never);
    const user = userEvent.setup();
    renderTab();

    expect(await screen.findByText('Chrome · Linux')).toBeInTheDocument();
    expect(screen.getByText(/ainda não usada/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Desconectar' }));
    // Confirmação do Popconfirm (segundo botão "Desconectar")
    await waitFor(() => expect(screen.getAllByRole('button', { name: 'Desconectar' })).toHaveLength(2));
    await user.click(screen.getAllByRole('button', { name: 'Desconectar' })[1]!);
    await waitFor(() => expect(revoke).toHaveBeenCalledWith('s1', expect.anything()));
  });

  it('mostra quando nenhuma extensão está conectada', async () => {
    vi.spyOn(extensionApi, 'list').mockResolvedValue([]);
    renderTab();
    expect(await screen.findByText('Nenhuma extensão conectada.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Baixar extensão/ })).toHaveAttribute('href', '/downloads/grupromo-extensao.zip');
  });
});
