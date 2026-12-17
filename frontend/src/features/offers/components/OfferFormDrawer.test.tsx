import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { offersApi, templatesApi, type Offer } from '../api/offersApi';
import { OfferFormDrawer } from './OfferFormDrawer';

function renderDrawer(onClose = () => {}) {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><OfferFormDrawer onClose={onClose} /></App>
    </QueryClientProvider>,
  );
}

describe('OfferFormDrawer', () => {
  beforeEach(() => {
    vi.spyOn(offersApi, 'categories').mockResolvedValue([]);
    vi.spyOn(templatesApi, 'list').mockResolvedValue([{ id: 't1', name: 'Padrão', body: '{titulo}', isDefault: true, updatedAt: '' }]);
    vi.spyOn(templatesApi, 'preview').mockResolvedValue({
      text: '*Fone*', length: 6, limit: 4096, exceedsLimit: false, hasImage: false, unknownVariables: [],
    });
  });
  afterEach(() => vi.restoreAllMocks());

  it('detecta a loja pelo link, calcula o desconto e cadastra a oferta', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(offersApi, 'create').mockResolvedValue({ id: 'o1' } as Offer);
    const onClose = vi.fn();
    renderDrawer(onClose);

    await user.type(screen.getByPlaceholderText(/https:\/\/www.loja.com.br/), 'https://www.amazon.com.br/dp/B0ABC');
    await user.type(screen.getByPlaceholderText(/Fone de Ouvido/), 'Fone JBL');
    const [promo, original] = screen.getAllByPlaceholderText('0,00') as [HTMLElement, HTMLElement];
    await user.type(original, '300');
    await user.type(promo, '210');
    await user.click(screen.getByPlaceholderText('Opcional')); // tira o foco do preço
    expect(await screen.findByText('30% de desconto')).toBeInTheDocument();
    expect(screen.getByTitle('Amazon')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Cadastrar oferta' }));

    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0]?.[0]).toEqual({
      productUrl: 'https://www.amazon.com.br/dp/B0ABC', title: 'Fone JBL', originalPrice: 300, promoPrice: 210,
      coupon: undefined, marketplace: 'AMAZON', category: undefined, description: undefined, imageId: undefined,
      status: 'ACTIVE',
    });
    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(await screen.findByText('*Fone*'.replace(/\*/g, ''))).toBeInTheDocument(); // prévia renderizada
  });

  it('aceita oferta com um único preço, sem promoção', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(offersApi, 'create').mockResolvedValue({ id: 'o2' } as Offer);
    renderDrawer();

    await user.type(screen.getByPlaceholderText(/https:\/\/www.loja.com.br/), 'https://link.amazon/B0a57OKHb');
    await user.type(screen.getByPlaceholderText(/Fone de Ouvido/), 'Zelda');
    await user.type(screen.getAllByPlaceholderText('0,00')[0]!, '401,95');
    await user.click(screen.getByRole('button', { name: 'Cadastrar oferta' }));

    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0]?.[0]).toMatchObject({ promoPrice: 401.95, originalPrice: undefined });
  });

  it('não envia quando o preço antes do desconto não é maior que o preço', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(offersApi, 'create');
    renderDrawer();

    await user.type(screen.getByPlaceholderText(/https:\/\/www.loja.com.br/), 'https://loja.com/p');
    await user.type(screen.getByPlaceholderText(/Fone de Ouvido/), 'Produto');
    const [promo, original] = screen.getAllByPlaceholderText('0,00') as [HTMLElement, HTMLElement];
    await user.type(original, '100');
    await user.type(promo, '120');
    await user.click(screen.getByRole('button', { name: 'Cadastrar oferta' }));

    expect(await screen.findByText('O preço antes do desconto precisa ser maior que o preço atual')).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });
});
