import { render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { MemoryRouter } from 'react-router-dom';
import { groupsApi, type Group, type SyncOverview } from './api/groupsApi';
import { GroupsPage } from './GroupsPage';

const sender = {
  instanceId: 'i1', instanceName: 'Vendas', phoneNumber: '5511999998888', instanceStatus: 'CONNECTED' as const,
  role: 'MEMBER' as const, status: 'ACTIVE' as const, priority: 1, canSend: true,
};
const groups: Group[] = [
  { id: 'g1', jid: '1@g.us', name: 'Promoções', participantsCount: 1200, announce: false, active: true, favorite: true,
    availability: 'AVAILABLE', lastSyncedAt: '2026-12-17T20:00:00Z', senders: [sender] },
  { id: 'g2', jid: '2@g.us', name: 'Avisos', participantsCount: 80, announce: true, active: false, favorite: false,
    availability: 'ADMINS_ONLY', lastSyncedAt: '2026-12-17T20:00:00Z', senders: [{ ...sender, canSend: false }] },
];

function overview(syncStatus: SyncOverview['instances'][number]['syncStatus']): SyncOverview {
  return {
    instances: [{ instanceId: 'i1', instanceName: 'Vendas', phoneNumber: '5511999998888', instanceStatus: 'CONNECTED',
      syncStatus, syncedAt: syncStatus === 'DONE' ? '2026-12-17T20:00:00Z' : undefined }],
    totalGroups: syncStatus === 'DONE' ? 2 : 0,
    activeGroups: syncStatus === 'DONE' ? 1 : 0,
  };
}

function renderPage() {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App><MemoryRouter><GroupsPage /></MemoryRouter></App>
    </QueryClientProvider>,
  );
}

describe('GroupsPage', () => {
  afterEach(() => vi.restoreAllMocks());

  it('lista os grupos e impede ativar grupo em que nenhum número pode publicar', async () => {
    vi.spyOn(groupsApi, 'syncStatus').mockResolvedValue(overview('DONE'));
    vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: groups, total: 2, page: 0, size: 20 });
    renderPage();

    expect(await screen.findByText('Promoções')).toBeInTheDocument();
    expect(screen.getByText('2 grupos · 1 ativo para publicações')).toBeInTheDocument();
    expect(screen.getByText('1.200')).toBeInTheDocument();

    const avisosRow = screen.getByText('Avisos').closest('tr')!;
    expect(within(avisosRow).getByText('Só administradores')).toBeInTheDocument();
    expect(within(avisosRow).getByRole('switch')).toBeDisabled();
    const promoRow = screen.getByText('Promoções').closest('tr')!;
    expect(within(promoRow).getByRole('switch')).toBeChecked();
  });

  it('busca automaticamente os grupos de um número que nunca foi sincronizado', async () => {
    vi.spyOn(groupsApi, 'syncStatus').mockResolvedValue(overview('NEVER'));
    vi.spyOn(groupsApi, 'list').mockResolvedValue({ items: [], total: 0, page: 0, size: 20 });
    const sync = vi.spyOn(groupsApi, 'sync').mockResolvedValue(overview('RUNNING'));
    renderPage();

    await waitFor(() => expect(sync).toHaveBeenCalledWith('i1'));
    expect(await screen.findByText(/buscando os grupos no WhatsApp/)).toBeInTheDocument();
    expect(sync).toHaveBeenCalledTimes(1);
  });
});
