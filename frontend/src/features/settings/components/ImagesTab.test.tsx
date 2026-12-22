import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { useAuthStore } from '@/features/auth/authStore';
import { settingsApi } from '../api/settingsApi';
import { ImagesTab } from './ImagesTab';

function renderTab(role: string) {
  useAuthStore.setState({ user: { role } as never });
  vi.spyOn(settingsApi, 'get').mockResolvedValue({ imageFormat: 'SQUARE_FIT' });
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><ImagesTab /></App>
    </QueryClientProvider>,
  );
}

describe('ImagesTab', () => {
  afterEach(() => vi.restoreAllMocks());

  it('mostra o formato atual e salva o escolhido', async () => {
    const update = vi.spyOn(settingsApi, 'update').mockImplementation((s) => Promise.resolve(s));
    renderTab('TENANT_ADMIN');
    expect(await screen.findByRole('radio', { name: /fundo branco/ })).toBeChecked();
    await userEvent.setup().click(screen.getByRole('radio', { name: /Original da loja/ }));
    await waitFor(() => expect(update.mock.calls[0]?.[0]).toEqual({ imageFormat: 'ORIGINAL' }));
    await waitFor(() => expect(screen.getByRole('radio', { name: /Original da loja/ })).toBeChecked());
  });

  it('operador só visualiza', async () => {
    renderTab('TENANT_USER');
    expect(await screen.findByRole('radio', { name: /fundo branco/ })).toBeDisabled();
  });
});
