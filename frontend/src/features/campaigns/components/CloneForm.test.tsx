import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App } from 'antd';
import { templatesApi } from '@/features/offers/api/offersApi';
import { groupsApi, type Group } from '@/features/groups/api/groupsApi';
import { whatsappApi, type WhatsAppInstance } from '@/features/whatsapp/api/whatsappApi';
import { groupLinksApi } from '@/features/grouplinks/api/groupLinksApi';
import { campaignsApi, type CampaignDetail } from '../api/campaignsApi';
import { CloneForm } from './CloneForm';

const group = (id: string, name: string, active: boolean) => ({ id, name, active, participantsCount: 10, senders: [] }) as unknown as Group;

it('liga uma clonagem: acompanha um grupo e publica em outro', async () => {
  vi.spyOn(whatsappApi, 'list').mockResolvedValue([{ id: 'i1', name: 'Vendas', status: 'CONNECTED' } as WhatsAppInstance]);
  vi.spyOn(groupLinksApi, 'list').mockResolvedValue([]);
  vi.spyOn(groupsApi, 'list').mockImplementation((f) => Promise.resolve({
    items: [group('g1', 'Concorrente', false), group('g2', 'Meu grupo', true)].filter((g) => !f.active || g.active), total: 2, page: 0, size: 50 }));
  vi.spyOn(templatesApi, 'list').mockResolvedValue([{ id: 't1', name: 'Padrão', body: '🔥 {titulo}', isDefault: true, updatedAt: '' }]);
  vi.spyOn(campaignsApi, 'limits').mockResolvedValue({
    minIntervalSeconds: 45, maxPerHour: 30, maxPerDay: 200, repeatGuardHours: 12, maxAttempts: 4, zone: 'America/Sao_Paulo' });
  const create = vi.spyOn(campaignsApi, 'create').mockResolvedValue({ summary: { id: 'c1' } } as CampaignDetail);
  const onClose = vi.fn();
  const user = userEvent.setup();
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <App><CloneForm onClose={onClose} /></App></QueryClientProvider>);

  await waitFor(() => expect(screen.getByLabelText('Texto da mensagem')).toHaveValue('🔥 {titulo}'));
  expect(screen.getByRole('button', { name: 'Ligar clonagem' })).toBeDisabled();
  await user.type(screen.getByLabelText('Nome'), 'Achados');
  const pick = async (label: string, option: string) => {
    await user.click(screen.getByRole('combobox', { name: label }));
    await user.click(await screen.findByText(option, { selector: '.ant-select-item-option-content *' }));
    await user.keyboard('{Escape}');
  };
  await pick('Grupos para acompanhar', 'Concorrente');
  await pick('Publicar em', 'Meu grupo');
  await user.click(screen.getByRole('combobox', { name: 'Números que publicam' }));
  await user.click(await screen.findByText('Vendas', { selector: '.ant-select-item-option-content' }));
  await user.click(screen.getByRole('button', { name: 'Ligar clonagem' }));

  await waitFor(() => expect(create).toHaveBeenCalled());
  expect(create.mock.calls[0]?.[0]).toMatchObject({ scheduleType: 'CLONE', sourceGroupIds: ['g1'], groupIds: ['g2'], linkIds: [],
    instanceIds: ['i1'], offersPerRun: 5, windowStart: '08:00', windowEnd: '22:00', templateId: 't1' });
  await waitFor(() => expect(onClose).toHaveBeenCalled());
  vi.restoreAllMocks();
});
