import { useEffect, useState } from 'react';
import { Button, Empty, Flex, Input, Result, Segmented, Space, Table, Tag, Tooltip, Typography } from 'antd';
import type { TableProps } from 'antd';
import { ClockCircleOutlined, CopyOutlined, NotificationOutlined, PlusOutlined } from '@ant-design/icons';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { useCampaigns, type CampaignStatus, type CampaignSummary } from './api/campaignsApi';
import { CampaignActions } from './components/CampaignActions';
import { TargetNames } from './components/CampaignTargets';
import { useCampaignManager } from './components/CampaignManager';
import { CAMPAIGN_STATUS, nextRunLabel, scheduleSummary } from './components/statusMeta';

type StatusView = 'all' | CampaignStatus;

export function CampaignsPage() {
  const manager = useCampaignManager();
  const [searchInput, setSearchInput] = useState('');
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<StatusView>('all');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  useEffect(() => {
    const t = setTimeout(() => { setSearch(searchInput.trim()); setPage(0); }, 300);
    return () => clearTimeout(t);
  }, [searchInput]);

  const campaigns = useCampaigns({ view: 'ALL', status: status === 'all' ? undefined : status, search: search || undefined, page, size });

  if (campaigns.isError && problemOf(campaigns.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }

  const columns: TableProps<CampaignSummary>['columns'] = [
    {
      title: 'Campanha', key: 'name',
      render: (_, c) => (
        <div>
          <Typography.Link strong onClick={() => manager.openDetail(c.id)}>{c.name}</Typography.Link>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            {c.scheduleType === 'CLONE' ? 'Clonagem' : `${c.offersCount} oferta(s)`} · {c.targets.filter((t) => t.active).length} grupo(s) · {c.instancesCount} número(s)
          </Typography.Text>
          {(c.status !== 'DRAFT' || c.targets.length > 0) && <TargetNames targets={c.targets} />}
        </div>
      ),
    },
    {
      title: 'Situação', key: 'status', width: 130,
      render: (_, c) => (
        <Tooltip title={c.pauseReason}>
          <Tag color={CAMPAIGN_STATUS[c.status].color}>{CAMPAIGN_STATUS[c.status].label}</Tag>
        </Tooltip>
      ),
    },
    {
      title: 'Agendamento', key: 'schedule', width: 260,
      render: (_, c) => (
        <div>
          <Typography.Text style={{ fontSize: 13 }}>{scheduleSummary(c)}</Typography.Text>
          {c.status === 'DRAFT' && <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12, marginTop: 4 }}>
            {c.offersCount === 0 ? 'Inclua ofertas para publicar' : 'Pronta para revisar e publicar'}</Typography.Text>}
          {c.nextRunAt && (c.status === 'PAUSED'
            ? <Typography.Text type="warning" style={{ display: 'block', fontSize: 12, marginTop: 4 }}>
                Pausada: não publica até ser retomada</Typography.Text>
            : <Typography.Text style={{ display: 'block', fontSize: 12, marginTop: 4, color: '#1E3A8A', fontWeight: 600 }}>
                <ClockCircleOutlined /> Próxima publicação: {nextRunLabel(c.nextRunAt)}</Typography.Text>)}
        </div>
      ),
    },
    {
      title: 'Publicações', key: 'stats', width: 220,
      render: (_, c) => (c.status === 'DRAFT' ? <Typography.Text type="secondary">—</Typography.Text> :
        <Space size={4} wrap>
          <Tag color="success">{c.stats.sent} enviadas</Tag>
          {c.stats.pending + c.stats.processing > 0 && <Tag>{c.stats.pending + c.stats.processing} aguardando</Tag>}
          {c.stats.failed > 0 && <Tag color="error">{c.stats.failed} falharam</Tag>}
        </Space>
      ),
    },
    { key: 'actions', width: 144, align: 'right', render: (_, c) => <CampaignActions campaign={c} compact onEdit={() => manager.edit(c.id)} /> },
  ];

  const filtered = Boolean(search || status !== 'all');
  return (
    <>
      <PageHeader title="Campanhas" subtitle="Publique ofertas nos seus grupos, agora ou de forma agendada."
        actions={<Space wrap>
          <Button icon={<CopyOutlined />} onClick={manager.createClone}>Clonar grupos</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={manager.create}>Nova campanha</Button>
        </Space>} />
      <Flex justify="space-between" wrap gap={12} style={{ marginBottom: 16 }}>
        <Input.Search placeholder="Buscar por nome" allowClear value={searchInput} style={{ maxWidth: 320 }}
          onChange={(e) => setSearchInput(e.target.value)} />
        <Segmented value={status} onChange={(v) => { setStatus(v as StatusView); setPage(0); }} options={[
          { value: 'all', label: 'Todas' },
          ...(['ACTIVE', 'DRAFT', 'PAUSED', 'COMPLETED', 'CANCELLED'] as CampaignStatus[])
            .map((s) => ({ value: s, label: `${CAMPAIGN_STATUS[s].label}s` })),
        ]} />
      </Flex>
      <Table rowKey="id" columns={columns} dataSource={campaigns.data?.items} loading={campaigns.isFetching}
        scroll={{ x: 900 }}
        pagination={{ current: page + 1, pageSize: size, total: campaigns.data?.total, showSizeChanger: true,
          onChange: (p, s) => { setPage(s !== size ? 0 : p - 1); setSize(s); } }}
        locale={{ emptyText: campaigns.isError
          ? <Result status="error" title="Não foi possível carregar as campanhas" subTitle={errorMessage(campaigns.error)} />
          : filtered ? <Empty description="Nenhuma campanha encontrada com esses filtros" />
          : <Empty image={<NotificationOutlined style={{ fontSize: 48, color: '#94A3B8' }} />}
            description="Nenhuma campanha ainda. Crie a primeira para publicar suas ofertas nos grupos.">
            <Button type="primary" icon={<PlusOutlined />} onClick={manager.create}>Nova campanha</Button>
          </Empty> }} />
      {manager.element}
    </>
  );
}
