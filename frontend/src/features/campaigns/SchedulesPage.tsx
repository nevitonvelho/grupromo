import { useState } from 'react';
import { Button, Card, Empty, Flex, Result, Segmented, Table, Tag, Tooltip, Typography } from 'antd';
import type { TableProps } from 'antd';
import { CalendarOutlined, UnorderedListOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { Link } from 'react-router-dom';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { messagesPerRun, useCampaigns, type CampaignSummary } from './api/campaignsApi';
import { CampaignActions } from './components/CampaignActions';
import { useCampaignManager } from './components/CampaignManager';
import { CAMPAIGN_STATUS, scheduleSummary } from './components/statusMeta';
import { SchedulesCalendar } from './SchedulesCalendar';

dayjs.extend(relativeTime);

/** Próximas execuções das campanhas ativas e pausadas. */
export function SchedulesPage() {
  const manager = useCampaignManager();
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [mode, setMode] = useState<'calendar' | 'list'>('calendar');
  const campaigns = useCampaigns(mode === 'calendar' ? { view: 'SCHEDULED', page: 0, size: 100 } : { view: 'SCHEDULED', page, size });

  if (campaigns.isError && problemOf(campaigns.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }

  const columns: TableProps<CampaignSummary>['columns'] = [
    {
      title: 'Próxima execução', key: 'next', width: 200,
      render: (_, c) => (
        <div>
          <Typography.Text strong>{dayjs(c.nextRunAt).format('DD/MM/YYYY HH:mm')}</Typography.Text>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            {dayjs(c.nextRunAt).isBefore(dayjs()) ? 'em instantes' : dayjs(c.nextRunAt).fromNow()}
          </Typography.Text>
        </div>
      ),
    },
    {
      title: 'Campanha', key: 'name',
      render: (_, c) => (
        <div>
          <Typography.Link onClick={() => manager.openDetail(c.id)}>{c.name}</Typography.Link>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            até {messagesPerRun(c)} publicação(ões) por execução
          </Typography.Text>
        </div>
      ),
    },
    { title: 'Frequência', key: 'schedule', render: (_, c) => scheduleSummary(c) },
    {
      title: 'Situação', key: 'status', width: 120,
      render: (_, c) => (
        <Tooltip title={c.pauseReason}><Tag color={CAMPAIGN_STATUS[c.status].color}>{CAMPAIGN_STATUS[c.status].label}</Tag></Tooltip>
      ),
    },
    { key: 'actions', width: 144, align: 'right', render: (_, c) => <CampaignActions campaign={c} compact onEdit={() => manager.edit(c.id)} /> },
  ];

  return (
    <>
      <PageHeader title="Agendamentos" subtitle="Próximas execuções das suas campanhas. Pause, retome ou cancele quando precisar."
        actions={<Segmented value={mode} onChange={(v) => setMode(v as 'calendar' | 'list')} options={[
          { value: 'calendar', label: 'Calendário', icon: <CalendarOutlined /> },
          { value: 'list', label: 'Lista', icon: <UnorderedListOutlined /> },
        ]} />} />
      {mode === 'calendar' ? (
        <Card styles={{ body: { padding: 16 } }}>
          {campaigns.isError
            ? <Result status="error" title="Não foi possível carregar os agendamentos" subTitle={errorMessage(campaigns.error)} />
            : <>
              <Flex gap={16} style={{ marginBottom: 8 }}>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  Passe o mouse para ver os horários; clique para abrir a campanha.
                </Typography.Text>
              </Flex>
              <SchedulesCalendar campaigns={campaigns.data?.items ?? []} onOpen={manager.openDetail} />
            </>}
        </Card>
      ) : <Table rowKey="id" columns={columns} dataSource={campaigns.data?.items} loading={campaigns.isFetching}
        scroll={{ x: 800 }}
        pagination={{ current: page + 1, pageSize: size, total: campaigns.data?.total,
          onChange: (p, s) => { setPage(s !== size ? 0 : p - 1); setSize(s); } }}
        locale={{ emptyText: campaigns.isError
          ? <Result status="error" title="Não foi possível carregar os agendamentos" subTitle={errorMessage(campaigns.error)} />
          : <Empty image={<CalendarOutlined style={{ fontSize: 48, color: '#94A3B8' }} />}
            description="Nenhuma execução agendada.">
            <Link to="/campanhas"><Button type="primary">Ir para Campanhas</Button></Link>
          </Empty> }} />}
      {manager.element}
    </>
  );
}
