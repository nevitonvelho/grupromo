import { App, Button, Space, Tooltip } from 'antd';
import { DeleteOutlined, EditOutlined, PauseCircleOutlined, PlayCircleOutlined, StopOutlined } from '@ant-design/icons';
import { errorMessage } from '@/shared/api/http';
import { campaignsApi, useCampaignMutation, type CampaignSummary } from '../api/campaignsApi';

/** Ações disponíveis conforme a situação da campanha (pausar, retomar, editar, cancelar). */
export function CampaignActions({ campaign, onEdit, onDeleted, compact }: {
  campaign: CampaignSummary; onEdit?: () => void; onDeleted?: () => void; compact?: boolean;
}) {
  const { message, modal } = App.useApp();
  const pause = useCampaignMutation(campaignsApi.pause);
  const resume = useCampaignMutation(campaignsApi.resume);
  const cancel = useCampaignMutation(campaignsApi.cancel);
  const deleteDraft = useCampaignMutation(campaignsApi.deleteDraft);
  const draft = campaign.status === 'DRAFT';
  const open = draft || campaign.status === 'ACTIVE' || campaign.status === 'PAUSED';
  if (!open) return null;

  const run = (fn: typeof pause, ok: string) => fn.mutate(campaign.id, {
    onSuccess: () => void message.success(ok),
    onError: (e) => void message.error(errorMessage(e)),
  });

  const button = (label: string, icon: React.ReactNode, onClick: () => void, opts: { danger?: boolean; loading?: boolean } = {}) =>
    compact
      ? <Tooltip title={label}><Button type="text" icon={icon} danger={opts.danger} loading={opts.loading} aria-label={label} onClick={onClick} /></Tooltip>
      : <Button icon={icon} danger={opts.danger} loading={opts.loading} onClick={onClick}>{label}</Button>;

  return (
    <Space size={compact ? 0 : 8}>
      {campaign.status === 'ACTIVE' && button('Pausar', <PauseCircleOutlined />, () => run(pause, 'Campanha pausada'),
        { loading: pause.isPending })}
      {campaign.status === 'PAUSED' && button('Retomar', <PlayCircleOutlined />, () => run(resume, 'Campanha retomada'),
        { loading: resume.isPending })}
      {campaign.editable && onEdit && button(draft ? 'Continuar' : 'Editar', <EditOutlined />, onEdit)}
      {draft && button('Excluir rascunho', <DeleteOutlined />, () => modal.confirm({
        title: `Excluir o rascunho “${campaign.name}”?`,
        content: 'Ele nunca publicou. As ofertas continuam no cadastro.',
        okText: 'Excluir', okButtonProps: { danger: true }, cancelText: 'Voltar',
        onOk: () => deleteDraft.mutateAsync(campaign.id).then(
          () => { void message.success('Rascunho excluído'); onDeleted?.(); },
          (e: unknown) => void message.error(errorMessage(e))),
      }), { danger: true })}
      {!draft && button('Cancelar campanha', <StopOutlined />, () => modal.confirm({
        title: `Cancelar a campanha “${campaign.name}”?`,
        content: 'As publicações que ainda não foram enviadas serão canceladas e a campanha não volta a executar. As já enviadas continuam no histórico.',
        okText: 'Cancelar campanha', okButtonProps: { danger: true }, cancelText: 'Voltar',
        onOk: () => cancel.mutateAsync(campaign.id).then(
          () => void message.success('Campanha cancelada'),
          (e: unknown) => void message.error(errorMessage(e))),
      }), { danger: true })}
    </Space>
  );
}
