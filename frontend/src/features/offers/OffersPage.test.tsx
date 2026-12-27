import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { offersApi, type Offer } from './api/offersApi';
import { OffersPage } from './OffersPage';

it('avisa as ofertas que saíram das campanhas e confere de novo na loja', async () => {
  const gone = {
    id: 'o', title: 'Fone', promoPrice: 10, productUrl: 'https://s.shopee.com.br/x', marketplace: 'SHOPEE', marketplaceLabel: 'Shopee',
    status: 'INACTIVE', sourceKey: 'SHOPEE:1:2', unavailableReason: 'O produto está esgotado na Shopee.', createdAt: '2026-12-27T00:00:00Z',
  } as Offer;
  const list = vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [gone], total: 1, page: 0, size: 20 });
  const check = vi.spyOn(offersApi, 'storeCheck').mockResolvedValue({ ...gone, status: 'ACTIVE', unavailableReason: undefined, promoPrice: 12 });
  const user = userEvent.setup();
  render(<QueryClientProvider client={new QueryClient()}><MemoryRouter initialEntries={['/ofertas?situacao=indisponiveis']}>
    <App><OffersPage /></App></MemoryRouter></QueryClientProvider>);

  expect(await screen.findByText('O produto está esgotado na Shopee.')).toBeInTheDocument();
  expect(screen.getByText('1 oferta saiu das campanhas: o produto acabou na loja.')).toBeInTheDocument();
  expect(list).toHaveBeenCalledWith(expect.objectContaining({ unavailable: true, size: 20 }));
  await user.click(screen.getByRole('button', { name: 'Ações de Fone' }));
  await user.click(await screen.findByText('Conferir na loja agora'));
  await waitFor(() => expect(check.mock.calls[0]?.[0]).toBe('o'));
  expect(await screen.findByText(/Disponível por/)).toBeInTheDocument();
});
