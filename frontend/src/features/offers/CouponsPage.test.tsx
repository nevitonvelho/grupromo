import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { offersApi, templatesApi, type Offer } from './api/offersApi';
import { CouponsPage } from './CouponsPage';

it('cadastra um cupom sugerindo a loja pelo link', async () => {
  vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 20 });
  vi.spyOn(templatesApi, 'list').mockResolvedValue([]);
  const create = vi.spyOn(offersApi, 'createCoupon').mockResolvedValue({ id: 'c' } as Offer);
  const user = userEvent.setup();
  render(<QueryClientProvider client={new QueryClient()}><MemoryRouter><App><CouponsPage /></App></MemoryRouter></QueryClientProvider>);

  await user.click(await screen.findByRole('button', { name: /Novo cupom/ }));
  await user.click(await screen.findByRole('button', { name: 'Cadastrar cupom' }));
  expect(await screen.findByText('Informe o desconto')).toBeInTheDocument();
  expect(create).not.toHaveBeenCalled();
  await user.type(screen.getByLabelText('Desconto'), 'R$ 20 OFF');
  await user.type(screen.getByLabelText('Código'), 'CASA20');
  await user.click(screen.getByLabelText('Link'));
  await user.paste('https://meli.la/2abcDEF');
  await user.click(screen.getByRole('button', { name: 'Cadastrar cupom' }));
  await waitFor(() => expect(create.mock.calls[0]?.[0]).toMatchObject(
    { title: 'R$ 20 OFF', coupon: 'CASA20', productUrl: 'https://meli.la/2abcDEF', marketplace: 'MERCADO_LIVRE', status: 'ACTIVE' }));
});
