import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { whatsappApi, type WhatsAppInstance } from '@/features/whatsapp/api/whatsappApi';
import { groupsApi } from '@/features/groups/api/groupsApi';
import { groupLinksApi, type GroupLink, type GroupLinkDetail } from '../api/groupLinksApi';
import { GroupLinkFormDrawer } from './GroupLinkFormDrawer';

const a = { id: 'a', name: 'Principal', status: 'CONNECTED', phoneNumber: '5546999990000' } as WhatsAppInstance;
const b = { id: 'b', name: 'Apoio', status: 'CONNECTED', phoneNumber: '5546988880000' } as WhatsAppInstance;

function renderForm(instances: WhatsAppInstance[], link?: GroupLink) {
  vi.spyOn(whatsappApi, 'list').mockResolvedValue(instances);
  vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 100 });
  const onClose = vi.fn();
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><GroupLinkFormDrawer link={link} onClose={onClose} /></App>
    </QueryClientProvider>,
  );
  return onClose;
}

async function fill(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText('Nome dos grupos'), 'Ofertas Tech');
  await user.click(screen.getByLabelText('Número administrador'));
  const options = await screen.findAllByText(/Principal ·/);
  await user.click(options.find((o) => o.closest('.ant-select-item-option'))!);
}

describe('GroupLinkFormDrawer', () => {
  afterEach(() => vi.restoreAllMocks());

  it('cria o link com o número escolhido como participante, sem virar admin', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(groupLinksApi, 'create').mockResolvedValue({ link: { id: 'l1' } } as GroupLinkDetail);
    const onClose = renderForm([a, b]);
    await fill(user);
    // Nenhum outro número entra sem ser escolhido
    await user.click(screen.getByRole('button', { name: 'Criar link' }));
    expect(await screen.findByText(/exige ao menos um participante/)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
    await user.click(screen.getByRole('checkbox', { name: /Apoio/ }));
    await user.click(screen.getByRole('button', { name: 'Criar link' }));

    await waitFor(() => expect(create).toHaveBeenCalled());
    expect(create.mock.calls[0]?.[0]).toMatchObject({
      name: 'Ofertas Tech', instanceId: 'a', maxParticipants: 1000, prepareAt: 950, switchAt: 990, onlyAdmins: true, onlyAdminsEdit: true, membersInvite: true,
      extraPhones: [], participantInstanceIds: ['b'], promoteParticipants: false, existingGroupId: undefined, slug: undefined,
    });
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });

  it('exige um participante quando há só um número', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(groupLinksApi, 'create');
    renderForm([a]);
    await fill(user);
    await user.click(screen.getByRole('button', { name: 'Criar link' }));
    expect(await screen.findByText(/exige ao menos um participante/)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });
});

describe('edição: aplicar aos grupos existentes', () => {
  afterEach(() => vi.restoreAllMocks());
  const link = {
    id: 'l1', name: 'Antigo', slug: 'antigo', instanceId: 'a', maxParticipants: 1000, prepareAt: 950, switchAt: 990,
    onlyAdmins: true, onlyAdminsEdit: true, membersInvite: false, extraPhones: ['5546999990000'], participantInstanceIds: [], promoteParticipants: false,
    numberPosition: 'PREFIX', startSeq: 1, groupsCount: 3, nextSeq: 4,
  } as unknown as GroupLink;

  it('marca o que mudou e permite desmarcar', async () => {
    const user = userEvent.setup();
    const update = vi.spyOn(groupLinksApi, 'update').mockResolvedValue({ link } as GroupLinkDetail);
    renderForm([a], link);
    const option = screen.getByRole('checkbox', { name: 'Nome e numeração' });
    expect(option).not.toBeChecked();
    // Sem descrição no link, não há o que aplicar
    expect(screen.getByRole('checkbox', { name: 'Descrição' })).toBeDisabled();
    await user.type(screen.getByRole('textbox', { name: 'Descrição' }), 'Regras');
    await user.type(screen.getByLabelText('Nome dos grupos'), ' 2');
    expect(option).toBeChecked();
    await user.click(screen.getByRole('button', { name: 'Salvar' }));
    await waitFor(() => expect(update).toHaveBeenCalledTimes(1));
    expect(update.mock.calls[0]?.[1]).toMatchObject({ name: 'Antigo 2', applyToExisting: ['NAME', 'DESCRIPTION'] });
    await user.click(option);
    await user.click(screen.getByRole('button', { name: 'Salvar' }));
    await waitFor(() => expect(update).toHaveBeenCalledTimes(2));
    expect(update.mock.calls[1]?.[1]).toMatchObject({ applyToExisting: ['DESCRIPTION'] });
  });
});

describe('groupName', () => {
  it('coloca o número no início ou no final, com ao menos 2 dígitos', async () => {
    const { groupName } = await import('../api/groupLinksApi');
    expect(groupName('Achadinhos', 'SUFFIX', 2)).toBe('Achadinhos #02');
    expect(groupName('Achadinhos', 'PREFIX', 10)).toBe('#10 Achadinhos');
    expect(groupName('Achadinhos', 'PREFIX', 123)).toBe('#123 Achadinhos');
  });
});
