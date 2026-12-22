import { useState } from 'react';
import {
  Alert, App, Button, Card, Col, Drawer, Dropdown, Empty, Flex, Progress, Result, Row, Skeleton, Switch, Table, Tag, Tooltip, Typography,
} from 'antd';
import { DeleteOutlined, EditOutlined, LinkOutlined, MoreOutlined, PlusOutlined, TeamOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import {
  GROUP_SETTING, LINK_STATE, groupLinksApi, useGroupLink, useGroupLinkMutation, useGroupLinks, type GroupLink,
} from './api/groupLinksApi';
import { GroupLinkFormDrawer } from './components/GroupLinkFormDrawer';

dayjs.extend(relativeTime);

/** Links de convite para landing pages, com criação automática de "Nome #02", "#03"… */
export function GroupLinksPage() {
  const links = useGroupLinks();
  const [form, setForm] = useState<{ key: number; link?: GroupLink } | null>(null);
  const [detailId, setDetailId] = useState<string>();

  if (links.isError && problemOf(links.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }
  const create = () => setForm({ key: Date.now() });

  return (
    <>
      <PageHeader title="Links de grupos"
        subtitle="Um link fixo para sua landing page que sempre leva a um grupo com vaga. Quando um grupo enche, o próximo é criado automaticamente."
        actions={<Button type="primary" icon={<PlusOutlined />} onClick={create}>Novo link</Button>} />
      {links.isLoading && <Skeleton active />}
      {links.isError && <Result status="error" title="Não foi possível carregar os links" subTitle={errorMessage(links.error)} />}
      {links.data && links.data.length === 0 && (
        <Card>
          <Empty image={<LinkOutlined style={{ fontSize: 48, color: '#94A3B8' }} />}
            description="Nenhum link ainda. Crie um link e coloque-o na sua landing page: as pessoas sempre caem em um grupo com vaga.">
            <Button type="primary" icon={<PlusOutlined />} onClick={create}>Novo link</Button>
          </Empty>
        </Card>
      )}
      <Row gutter={[16, 16]}>
        {links.data?.map((l) => (
          <Col key={l.id} xs={24} lg={12}>
            <LinkCard link={l} onEdit={() => setForm({ key: Date.now(), link: l })} onOpen={() => setDetailId(l.id)} />
          </Col>
        ))}
      </Row>
      {form && <GroupLinkFormDrawer key={form.key} link={form.link} onClose={() => setForm(null)} />}
      {detailId && <SequenceDrawer id={detailId} onClose={() => setDetailId(undefined)} />}
    </>
  );
}

function LinkCard({ link, onEdit, onOpen }: { link: GroupLink; onEdit: () => void; onOpen: () => void }) {
  const { message, modal } = App.useApp();
  const toggle = useGroupLinkMutation((enabled: boolean) => groupLinksApi.setEnabled(link.id, enabled));
  const remove = useGroupLinkMutation(() => groupLinksApi.remove(link.id));
  const count = link.current?.participantsCount ?? 0;
  const percent = Math.min(100, Math.round((count / link.maxParticipants) * 100));

  return (
    <Card title={<Flex align="center" gap={8}><LinkOutlined />{link.name}</Flex>}
      extra={<Flex align="center" gap={8}>
        <Tooltip title={link.enabled ? 'Pausar o link (a landing page mostra "indisponível")' : 'Ativar o link'}>
          <Switch size="small" checked={link.enabled} loading={toggle.isPending} aria-label="Link ativo"
            onChange={(v) => toggle.mutate(v, { onError: (e) => void message.error(errorMessage(e)) })} />
        </Tooltip>
        <Dropdown trigger={['click']} menu={{ items: [
          { key: 'edit', icon: <EditOutlined />, label: 'Editar', onClick: onEdit },
          { key: 'del', icon: <DeleteOutlined />, danger: true, label: 'Excluir link', onClick: () => modal.confirm({
            title: `Excluir o link “${link.name}”?`,
            content: 'O endereço para de funcionar na sua landing page. Os grupos continuam existindo no WhatsApp e no Grupromo.',
            okText: 'Excluir', okButtonProps: { danger: true }, cancelText: 'Cancelar',
            onOk: () => remove.mutateAsync(undefined).then(() => void message.success('Link excluído'),
              (e: unknown) => void message.error(errorMessage(e))),
          }) },
        ] }}>
          <Button type="text" icon={<MoreOutlined />} aria-label={`Ações de ${link.name}`} />
        </Dropdown>
      </Flex>}>
      <Flex vertical gap={12}>
        <Typography.Paragraph copyable={{ text: link.publicUrl, tooltips: ['Copiar link', 'Copiado!'] }}
          style={{ margin: 0, background: '#F8FAFC', border: '1px solid #E2E8F0', borderRadius: 8, padding: '6px 10px' }}>
          <Typography.Text code style={{ background: 'none', border: 'none' }}>{link.publicUrl}</Typography.Text>
        </Typography.Paragraph>
        {!link.enabled && <Alert type="warning" showIcon message="Link pausado: quem acessar vê “grupo indisponível”." />}
        {link.lastError && <Alert type="error" showIcon message={link.lastError}
          description={link.lastErrorAt ? `Desde ${dayjs(link.lastErrorAt).format('DD/MM HH:mm')}. Tentamos de novo a cada 30 s.` : undefined} />}
        {link.current ? (
          <div>
            <Flex justify="space-between">
              <Typography.Text>Recebendo pessoas: <Typography.Text strong>{link.current.name}</Typography.Text></Typography.Text>
              <Typography.Text type="secondary">{count} / {link.maxParticipants}</Typography.Text>
            </Flex>
            <Progress percent={percent} showInfo={false}
              status={count >= link.switchAt ? 'exception' : count >= link.prepareAt ? 'active' : 'normal'} />
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              Próximo grupo criado em {link.prepareAt} · link trocado em {link.switchAt}
            </Typography.Text>
          </div>
        ) : <Typography.Text type="secondary">Nenhum grupo recebendo pessoas no momento.</Typography.Text>}
        <Flex justify="space-between" align="center" wrap gap={8}>
          <Flex gap={16}>
            <Tooltip title="Acessos ao link"><Typography.Text type="secondary">{link.clicks} acessos</Typography.Text></Tooltip>
            <Typography.Text type="secondary">{link.groupsCount} grupo(s) · {link.instanceName ?? 'sem número'}</Typography.Text>
          </Flex>
          <Button size="small" icon={<TeamOutlined />} onClick={onOpen}>Ver grupos</Button>
        </Flex>
      </Flex>
    </Card>
  );
}

function SequenceDrawer({ id, onClose }: { id: string; onClose: () => void }) {
  const detail = useGroupLink(id);
  return (
    <Drawer open onClose={onClose} width="min(720px, 100vw)" title={detail.data ? `Grupos de “${detail.data.link.name}”` : 'Grupos'}>
      {detail.isLoading && <Skeleton active />}
      {detail.isError && <Result status="error" title="Não foi possível carregar" subTitle={errorMessage(detail.error)} />}
      {detail.data && (
        <Table rowKey="id" size="small" pagination={false} dataSource={detail.data.groups}
          columns={[
            { title: '#', key: 'seq', width: 50, render: (_, g) => g.seq ?? '—' },
            { title: 'Grupo', key: 'name', render: (_, g) => (
              <>
                {g.name}
                {g.pendingSettings.length > 0 && (
                  <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
                    Atualizando no WhatsApp: {g.pendingSettings.map((x) => GROUP_SETTING[x].toLowerCase()).join(', ')}…
                  </Typography.Text>
                )}
                {g.settingsError && <Typography.Text type="danger" style={{ display: 'block', fontSize: 12 }}>{g.settingsError}</Typography.Text>}
              </>
            ) },
            { title: 'Participantes', key: 'p', width: 120,
              render: (_, g) => `${g.participantsCount ?? '?'} / ${detail.data.link.maxParticipants}` },
            { title: 'Situação', key: 's', width: 160,
              render: (_, g) => g.state && <Tag color={LINK_STATE[g.state].color}>{LINK_STATE[g.state].label}</Tag> },
            { key: 'invite', width: 60, render: (_, g) => g.inviteUrl && (
              <Typography.Text copyable={{ text: g.inviteUrl, tooltips: ['Copiar convite direto', 'Copiado!'] }} />
            ) },
          ]} />
      )}
    </Drawer>
  );
}
