import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import type { ReactNode } from 'react';
import { MemoryRouter } from 'react-router-dom';
import { useAuthStore } from '@/features/auth/authStore';
import { storesApi, type ImportedOffer, type StoreIntegration } from '../api/storesApi';
import { StoreSearchDrawer } from './StoreSearchDrawer';
import { StoresTab } from './StoresTab';

const off: StoreIntegration[] = [
  { marketplace: 'AMAZON', label: 'Amazon', connected: false },
  { marketplace: 'SHOPEE', label: 'Shopee', connected: false },
];
const on: StoreIntegration[] = [
  { marketplace: 'AMAZON', label: 'Amazon', connected: true, credentialId: 'cred-1', credentialVersion: '3.1', partnerTag: 'loja-20' },
  off[1]!,
];

function show(node: ReactNode) {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter><App>{node}</App></MemoryRouter>
    </QueryClientProvider>,
  );
}

function role(value: 'TENANT_ADMIN' | 'TENANT_USER') {
  useAuthStore.setState({ user: { role: value } as never });
}

describe('StoresTab', () => {
  it('conecta a Shopee com App ID e senha', async () => {
    role('TENANT_ADMIN');
    vi.spyOn(storesApi, 'list').mockResolvedValue(off);
    const connect = vi.spyOn(storesApi, 'connect').mockResolvedValue({ ...off[1]!, connected: true });
    const user = userEvent.setup();
    show(<StoresTab />);
    await user.click(await screen.findByRole('button', { name: 'Conectar Shopee' }));
    await user.type(await screen.findByLabelText('App ID'), '12345678');
    await user.click(screen.getByRole('button', { name: 'Testar e salvar' }));
    expect(await screen.findByText('Informe a chave secreta')).toBeInTheDocument();
    expect(connect).not.toHaveBeenCalled();
    await user.type(screen.getByLabelText('Senha da API (Secret)'), 'segredo');
    await user.click(screen.getByRole('button', { name: 'Testar e salvar' }));
    await waitFor(() => expect(connect).toHaveBeenCalledWith('SHOPEE', expect.objectContaining({ credentialId: '12345678', secret: 'segredo' })));
  });

  it('ao alterar a mesma credencial, a chave pode ficar em branco', async () => {
    role('TENANT_ADMIN');
    vi.spyOn(storesApi, 'list').mockResolvedValue(on);
    const connect = vi.spyOn(storesApi, 'connect').mockResolvedValue(on[0]!);
    const user = userEvent.setup();
    show(<StoresTab />);
    await user.click(await screen.findByRole('button', { name: 'Alterar' }));
    expect(await screen.findByText('Deixe em branco para manter a chave salva.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Testar e salvar' }));
    await waitFor(() => expect(connect).toHaveBeenCalledWith('AMAZON', expect.objectContaining({ partnerTag: 'loja-20', credentialVersion: '3.1' })));
  });

  it('Mercado Livre é conectado pela extensão, sem formulário nem busca', async () => {
    role('TENANT_ADMIN');
    const meli: StoreIntegration = { marketplace: 'MERCADO_LIVRE', label: 'Mercado Livre', connected: false };
    const list = vi.spyOn(storesApi, 'list').mockResolvedValue([meli]);
    show(<StoresTab />);
    expect(await screen.findByText('Enviar meu login do Mercado Livre')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
    list.mockResolvedValue([{ ...meli, connected: true }]);
    show(<StoreSearchDrawer onClose={() => {}} onImported={() => {}} />);
    expect(await screen.findByText('Nenhuma loja conectada')).toBeInTheDocument();
  });

  it('usuário comum não vê ações de configuração', async () => {
    role('TENANT_USER');
    vi.spyOn(storesApi, 'list').mockResolvedValue(on);
    show(<StoresTab />);
    expect(await screen.findByText('Conectada')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });
});

describe('StoreSearchDrawer', () => {
  it('orienta a conectar quando não há loja', async () => {
    vi.spyOn(storesApi, 'list').mockResolvedValue(off);
    show(<StoreSearchDrawer onClose={() => {}} onImported={() => {}} />);
    expect(await screen.findByText('Nenhuma loja conectada')).toBeInTheDocument();
  });

  it('busca e entrega o produto escolhido para revisão', async () => {
    vi.spyOn(storesApi, 'list').mockResolvedValue(on);
    const search = vi.spyOn(storesApi, 'search').mockResolvedValue({ page: 1, hasNext: false, items: [{
      key: 'AMAZON:B0ABCDEFGH', title: 'Fone JBL', price: 99.9, available: true, pageUrl: 'https://www.amazon.com.br/dp/B0ABCDEFGH',
      affiliateUrl: 'https://www.amazon.com.br/dp/B0ABCDEFGH?tag=loja-20',
    }] });
    const draft = { title: 'Fone JBL', sourceKey: 'AMAZON:B0ABCDEFGH' } as ImportedOffer;
    const importProduct = vi.spyOn(storesApi, 'importProduct').mockResolvedValue(draft);
    const onImported = vi.fn();
    const user = userEvent.setup();
    show(<StoreSearchDrawer onClose={() => {}} onImported={onImported} />);
    await user.type(await screen.findByPlaceholderText(/produto da Amazon/), 'fone{Enter}');
    await user.click(await screen.findByRole('button', { name: 'Criar oferta de Fone JBL' }));
    expect(search).toHaveBeenCalledWith('AMAZON', 'fone', 1);
    await waitFor(() => expect(onImported.mock.calls[0]?.[0]).toBe(draft));
    expect(importProduct).toHaveBeenCalledWith('AMAZON', 'AMAZON:B0ABCDEFGH');
  });
});
