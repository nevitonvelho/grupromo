import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { offersApi, templatesApi, type Offer } from '@/features/offers/api/offersApi';
import { groupsApi, type Group } from '@/features/groups/api/groupsApi';
import { whatsappApi, type WhatsAppInstance } from '@/features/whatsapp/api/whatsappApi';
import { groupLinksApi, type GroupLinkDetail } from '@/features/grouplinks/api/groupLinksApi';
import { campaignsApi, estimateRun, type CampaignDetail, type CampaignSummary } from '../api/campaignsApi';
import { CampaignWizard } from './CampaignWizard';

const offer = { id: 'o1', title: 'Fone JBL', promoPrice: 99.9, marketplaceLabel: 'Amazon', status: 'ACTIVE' } as Offer;
const instance = { id: 'i1', name: 'Vendas', status: 'CONNECTED', phoneNumber: '5546999990000' } as WhatsAppInstance;
const group = (id: string, name: string, canSend: boolean) => ({
  id, name, jid: `${id}@g.us`, participantsCount: 10, announce: !canSend, active: true, favorite: false,
  availability: 'AVAILABLE',
  senders: [{ instanceId: 'i1', instanceName: 'Vendas', role: 'MEMBER', status: 'ACTIVE', priority: 0, canSend }],
}) as Group;

function renderWizard(onClose = vi.fn(), campaign?: CampaignDetail) {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><CampaignWizard campaign={campaign} onClose={onClose} /></App>
    </QueryClientProvider>,
  );
  return onClose;
}

describe('CampaignWizard', () => {
  beforeEach(() => {
    vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [offer], total: 1, page: 0, size: 10 });
    vi.spyOn(whatsappApi, 'list').mockResolvedValue([instance]);
    vi.spyOn(groupLinksApi, 'list').mockResolvedValue([]);
    vi.spyOn(groupsApi, 'list').mockResolvedValue({
      items: [group('g1', 'Teste Grupix', true), group('g2', 'Avisos', false)], total: 2, page: 0, size: 20,
    });
    vi.spyOn(templatesApi, 'list').mockResolvedValue([{ id: 't1', name: 'Padrão', body: '🔥 {titulo}', isDefault: true, updatedAt: '' }]);
    vi.spyOn(templatesApi, 'preview').mockResolvedValue({
      text: '🔥 Fone JBL', length: 11, limit: 4096, exceedsLimit: false, hasImage: false, unknownVariables: [],
    });
    vi.spyOn(campaignsApi, 'limits').mockResolvedValue({
      minIntervalSeconds: 45, maxPerHour: 30, maxPerDay: 200, repeatGuardHours: 12, maxAttempts: 4, zone: 'America/Sao_Paulo',
    });
  });
  afterEach(() => vi.restoreAllMocks());

  it('cria uma campanha imediata passando por todas as etapas', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(campaignsApi, 'create').mockResolvedValue({ summary: { id: 'c1' } } as CampaignDetail);
    const onClose = renderWizard();
    const next = () => user.click(screen.getByRole('button', { name: 'Continuar' }));

    expect(await screen.findByText('Sem ofertas, a campanha fica como rascunho')).toBeInTheDocument();
    await user.click(within(await screen.findByRole('row', { name: /Fone JBL/ })).getByRole('checkbox'));
    await next();

    await user.click(await screen.findByRole('checkbox', { name: /Vendas/ }));
    await next();

    // Grupo em que o número não pode publicar fica bloqueado
    const avisos = await screen.findByRole('row', { name: /Avisos/ });
    expect(within(avisos).getByRole('checkbox')).toBeDisabled();
    await user.click(within(screen.getByRole('row', { name: /Teste Grupix/ })).getByRole('checkbox'));
    await next();

    // Texto vem do modelo padrão, com prévia
    expect(await screen.findByLabelText('Texto da mensagem')).toHaveValue('🔥 {titulo}');
    expect(await screen.findByText('🔥 Fone JBL')).toBeInTheDocument();
    await next();

    await next(); // agendamento: "Agora" é o padrão
    await user.type(screen.getByLabelText('Nome da campanha'), 'Natal');
    await user.click(screen.getByRole('button', { name: 'Publicar agora' }));

    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0]?.[0]).toMatchObject({
      name: 'Natal', offerIds: ['o1'], instanceIds: ['i1'], groupIds: ['g1'], templateId: 't1',
      messageBody: '🔥 {titulo}', scheduleType: 'NOW', intervalSeconds: 60, startAt: undefined,
    });
    await waitFor(() => expect(onClose).toHaveBeenCalledWith({ summary: { id: 'c1' } }));
  });
});

describe('CampaignWizard (rascunho)', () => {
  it('salva sem ofertas, pedindo só o nome, e não oferece publicar', async () => {
    vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [offer], total: 1, page: 0, size: 10 });
    vi.spyOn(whatsappApi, 'list').mockResolvedValue([instance]);
    vi.spyOn(groupLinksApi, 'list').mockResolvedValue([]);
    vi.spyOn(templatesApi, 'list').mockResolvedValue([]);
    const create = vi.spyOn(campaignsApi, 'create').mockResolvedValue({ summary: { id: 'c1' } } as CampaignDetail);
    const user = userEvent.setup();
    renderWizard();

    await user.click(screen.getByRole('button', { name: 'Salvar rascunho' }));
    expect(await screen.findByText('Dê um nome para salvar o rascunho.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Publicar agora' })).not.toBeInTheDocument();
    await user.type(screen.getByLabelText('Nome da campanha'), 'Verão');
    await user.click(screen.getByRole('button', { name: 'Salvar rascunho' }));
    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0]?.[0]).toMatchObject({ name: 'Verão', offerIds: [], draft: true });
    vi.restoreAllMocks();
  });
});

describe('CampaignWizard (edição)', () => {
  it('edita uma campanha que já publicou, retira oferta desativada e mantém o início', async () => {
    vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [offer], total: 1, page: 0, size: 10 });
    vi.spyOn(whatsappApi, 'list').mockResolvedValue([instance]);
    vi.spyOn(groupLinksApi, 'list').mockResolvedValue([]);
    // O link traz o grupo já escolhido (não conta duas vezes), outro em uso e um ainda vazio
    vi.spyOn(groupLinksApi, 'get').mockResolvedValue({ link: { id: 'l1', name: 'Promo' }, groups: [
      { id: 'g1', name: 'Teste Grupix', state: 'FULL' }, { id: 'g10', name: 'Promo #10', seq: 10, state: 'CURRENT' },
      { id: 'g11', name: 'Promo #11', seq: 11, state: 'PREPARED' }] } as unknown as GroupLinkDetail);
    vi.spyOn(templatesApi, 'list').mockResolvedValue([]);
    vi.spyOn(campaignsApi, 'limits').mockResolvedValue({
      minIntervalSeconds: 45, maxPerHour: 30, maxPerDay: 200, repeatGuardHours: 12, maxAttempts: 4, zone: '',
    });
    const update = vi.spyOn(campaignsApi, 'update').mockResolvedValue({ summary: { id: 'c1' } } as CampaignDetail);
    const startAt = '2020-01-01T12:00:00.000Z';
    const user = userEvent.setup();
    renderWizard(undefined, {
      summary: { id: 'c1', name: 'Ofertas dia', status: 'ACTIVE', scheduleType: 'RECURRING', startAt, runCount: 3,
        repeatEveryMinutes: 60, intervalSeconds: 60, nextRunAt: new Date(Date.now() + 3.6e6).toISOString(), targets: [],
        stats: { pending: 0, processing: 0, sent: 34, failed: 0, cancelled: 0 } },
      messageBody: '{titulo}', offers: [{ id: 'o1', name: 'Fone JBL', active: true }, { id: 'o2', name: 'Oferta antiga', active: false }],
      groups: [{ id: 'g1', name: 'Teste Grupix' }], links: [{ id: 'l1', name: 'Promo' }], instances: [{ id: 'i1', name: 'Vendas' }],
    } as unknown as CampaignDetail);

    expect(screen.getByText(/não é preciso publicar de novo/)).toBeInTheDocument();
    expect(await screen.findByText('Promo #10')).toBeInTheDocument();
    expect(screen.queryByText('Promo #11')).not.toBeInTheDocument();
    expect(screen.getByText(/2 oferta\(s\) × 2 grupo\(s\) = 4/)).toBeInTheDocument();
    await user.click(screen.getByLabelText('Retirar Oferta antiga'));
    expect(screen.queryByLabelText('Retirar Fone JBL')).not.toBeInTheDocument();

    // Na etapa Grupos, o que entra pelo link fica marcado e travado na tabela
    vi.spyOn(groupsApi, 'list').mockResolvedValue({
      items: [group('g10', 'Promo #10', true), group('g3', 'Avulso', true)], total: 2, page: 0, size: 20 });
    await user.click(screen.getByText('Grupos'));
    const viaLink = within(await screen.findByRole('row', { name: /Promo #10/ })).getByRole('checkbox');
    expect(viaLink).toBeChecked();
    expect(viaLink).toBeDisabled();
    await user.click(within(screen.getByRole('row', { name: /Avulso/ })).getByRole('checkbox'));
    expect(screen.getByText('Publica em 3 grupo(s)')).toBeInTheDocument();

    // Rodadas: atalhos e máximo recomendado (30 por hora ÷ 3 grupos)
    await user.click(screen.getByText('Agendamento'));
    await user.click(await screen.findByRole('button', { name: 'Máximo recomendado (10)' }));
    await user.click(screen.getByText('Ofertas'));
    await user.click(await screen.findByRole('button', { name: 'Fixar Fone JBL' }));

    // Salva da própria etapa, sem passar pelas demais
    await user.click(screen.getByRole('button', { name: 'Salvar alterações' }));

    await waitFor(() => expect(update).toHaveBeenCalled());
    expect(update.mock.calls[0]).toMatchObject(['c1', { offerIds: ['o1'], groupIds: ['g1', 'g3'], linkIds: ['l1'], startAt, repeatEveryMinutes: 60,
      offersPerRun: 10, pinnedOfferIds: ['o1'], pinnedPerRun: 2, pinnedEveryRuns: 1, mixOffers: true }]);
    vi.restoreAllMocks();
  });
});

describe('splitRound', () => {
  it('reserva a cota das fixadas e sempre deixa lugar para a fila', async () => {
    const { splitRound } = await import('../api/campaignsApi');
    expect(splitRound(50, 10, 10, 2)).toEqual({ fixed: 2, fresh: 8 });
    expect(splitRound(50, 10, 5, 8)).toEqual({ fixed: 4, fresh: 1 });
    expect(splitRound(10, 10, 5, 8)).toEqual({ fixed: 5, fresh: 0 });
  });
});

describe('estimateRun', () => {
  const limits = { minIntervalSeconds: 45, maxPerHour: 30, maxPerDay: 200, repeatGuardHours: 12, maxAttempts: 4, zone: '' };

  it('divide as mensagens entre os números e respeita o limite por hora', () => {
    expect(estimateRun(10, 2, 60, limits)).toEqual({ perNumber: 5, seconds: 4 * 75, exceedsDaily: false });
    expect(estimateRun(61, 1, 45, limits).seconds).toBe(2 * 3600);
    expect(estimateRun(250, 1, 45, limits).exceedsDaily).toBe(true);
  });
});

describe('upcomingRuns', () => {
  const base = {
    id: 'c', name: 'c', status: 'ACTIVE', scheduleType: 'RECURRING', startAt: '', intervalSeconds: 60, runCount: 0,
    offersCount: 1, groupsCount: 1, linksCount: 0, instancesCount: 1, editable: true, acceptsOffers: true, createdAt: '', targets: [], pinnedCount: 0, pinnedPerRun: 2, pinnedEveryRuns: 1, mixOffers: true,
    stats: { pending: 0, processing: 0, sent: 0, failed: 0, cancelled: 0 },
  } satisfies CampaignSummary;

  it('repete no intervalo, respeita a janela e o término', async () => {
    const { upcomingRuns } = await import('../api/campaignsApi');
    const start = new Date(2026, 11, 17, 20, 0);
    const runs = upcomingRuns({ ...base, nextRunAt: start.toISOString(), repeatEveryMinutes: 120,
      windowStart: '08:00:00', windowEnd: '22:00:00', endAt: new Date(2026, 11, 18, 12, 0).toISOString() },
    new Date(2026, 11, 1), new Date(2026, 11, 31));
    expect(runs.map((d) => `${d.getDate()} ${d.getHours()}h`)).toEqual(['17 20h', '18 8h', '18 10h', '18 12h']);
  });

  it('campanha única tem só uma execução', async () => {
    const { upcomingRuns } = await import('../api/campaignsApi');
    const at = new Date(2026, 11, 20, 9, 0);
    expect(upcomingRuns({ ...base, scheduleType: 'ONCE', nextRunAt: at.toISOString() },
      new Date(2026, 11, 1), new Date(2026, 11, 31))).toEqual([at]);
  });
});

describe('CampaignWizard (números fora do grupo)', () => {
  it('avisa quem será adicionado e quem precisa entrar pelo WhatsApp', async () => {
    const maicon = { id: 'i2', name: 'Maicon', status: 'CONNECTED', phoneNumber: '5546999222725' } as WhatsAppInstance;
    const withAdmin = group('g1', 'Comparacel', true);
    withAdmin.senders[0] = { ...withAdmin.senders[0]!, role: 'ADMIN', instanceStatus: 'CONNECTED' };
    vi.spyOn(offersApi, 'list').mockResolvedValue({ items: [offer], total: 1, page: 0, size: 10 });
    vi.spyOn(whatsappApi, 'list').mockResolvedValue([instance, maicon]);
    vi.spyOn(groupLinksApi, 'list').mockResolvedValue([]);
    vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: [withAdmin, group('g2', 'Sem admin', true)], total: 2, page: 0, size: 100 });
    vi.spyOn(templatesApi, 'list').mockResolvedValue([]);
    const user = userEvent.setup();
    renderWizard(undefined, {
      summary: { id: 'c1', name: 'Ofertas dia', status: 'DRAFT', scheduleType: 'NOW', runCount: 0, intervalSeconds: 60, targets: [],
        stats: { pending: 0, processing: 0, sent: 0, failed: 0, cancelled: 0 } },
      messageBody: '{titulo}', offers: [{ id: 'o1', name: 'Fone JBL', active: true }], links: [],
      groups: [{ id: 'g1', name: 'Comparacel' }, { id: 'g2', name: 'Sem admin' }], instances: [{ id: 'i1', name: 'Vendas' }],
    } as unknown as CampaignDetail);
    await user.click(screen.getByRole('button', { name: 'Continuar' }));
    const box = await screen.findByRole('checkbox', { name: /Maicon/ });
    expect(screen.queryByText(/Ainda não está em/)).not.toBeInTheDocument();
    await user.click(box);
    expect(await screen.findByText(/Ainda não está em Comparacel\. Depois de salvar/)).toBeInTheDocument();
    expect(screen.getByText(/Não está em Sem admin, e nenhum número seu/)).toBeInTheDocument();
    vi.restoreAllMocks();
  });
});
