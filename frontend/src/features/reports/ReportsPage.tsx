import { useState } from 'react';
import { Button, Card, Col, DatePicker, Empty, Flex, Result, Row, Segmented, Select, Skeleton, Statistic, Table, Tabs, Tag, Typography } from 'antd';
import type { TableProps } from 'antd';
import { BarChartOutlined } from '@ant-design/icons';
import dayjs, { type Dayjs } from 'dayjs';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { useCampaigns } from '@/features/campaigns/api/campaignsApi';
import { PUBLICATION_STATUS } from '@/features/campaigns/components/statusMeta';
import { useGroups } from '@/features/groups/api/groupsApi';
import { useInstances } from '@/features/whatsapp/api/whatsappApi';
import { GroupsReport } from './GroupsReport';
import { HourChart, Legend, PeriodChart } from './charts';
import { formatRate, successRate, toBuckets, usePublicationReport, type PublicationReport, type ReportBucket, type ReportRow } from './reportsApi';

const PRESETS = [
  { value: 1, label: 'Hoje' },
  { value: 7, label: '7 dias' },
  { value: 30, label: '30 dias' },
  { value: 90, label: '90 dias' },
];
const lastDays = (n: number): [Dayjs, Dayjs] => [dayjs().subtract(n - 1, 'day').startOf('day'), dayjs().startOf('day')];
const number = (n: number) => n.toLocaleString('pt-BR');

export function ReportsPage() {
  const [params, setParams] = useSearchParams();
  return (
    <>
      <PageHeader title="Relatórios" subtitle="O que foi publicado, o que não saiu e como os seus grupos estão crescendo." />
      <Tabs activeKey={params.get('aba') === 'grupos' ? 'grupos' : 'publicacoes'} destroyOnHidden
        onChange={(aba) => setParams(aba === 'grupos' ? { aba } : {}, { replace: true })} items={[
          { key: 'publicacoes', label: 'Publicações', children: <PublicationsReport /> },
          { key: 'grupos', label: 'Grupos', children: <GroupsReport /> },
        ]} />
    </>
  );
}

function PublicationsReport() {
  const navigate = useNavigate();
  const [preset, setPreset] = useState<number | null>(7);
  const [custom, setCustom] = useState<[Dayjs, Dayjs]>(() => lastDays(7));
  const [campaignId, setCampaignId] = useState<string>();
  const [instanceId, setInstanceId] = useState<string>();
  const [groupId, setGroupId] = useState<string>();
  const [groupSearch, setGroupSearch] = useState('');

  const range = preset ? lastDays(preset) : custom;
  const campaigns = useCampaigns({ view: 'ALL', page: 0, size: 100 });
  const instances = useInstances();
  const groups = useGroups({ search: groupSearch || undefined, page: 0, size: 50 });
  const report = usePublicationReport({
    from: range[0].format('YYYY-MM-DD'), to: range[1].format('YYYY-MM-DD'), campaignId, instanceId, groupId,
  });

  if (report.isError && problemOf(report.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }

  const r = report.data;
  const filtered = Boolean(campaignId || instanceId || groupId);
  const empty = r && r.totals.sent + r.totals.failed + r.totals.cancelled + r.totals.pending === 0;
  return (
    <>
      <Flex wrap gap={12} style={{ marginBottom: 24 }}>
        <Segmented value={preset ?? 0} onChange={(v) => setPreset(v)} options={PRESETS} aria-label="Período" />
        <DatePicker.RangePicker format="DD/MM/YYYY" style={{ width: 250 }} value={range} allowClear={false} aria-label="Período personalizado"
          disabledDate={(d) => d.isAfter(dayjs(), 'day')}
          onChange={(v) => { if (v?.[0] && v[1]) { setCustom([v[0], v[1]]); setPreset(null); } }} />
        <Select allowClear showSearch optionFilterProp="label" placeholder="Campanha" style={{ width: 190 }} value={campaignId}
          aria-label="Filtrar por campanha" onChange={setCampaignId}
          options={campaigns.data?.items.map((c) => ({ value: c.id, label: c.name }))} />
        <Select allowClear showSearch filterOption={false} onSearch={setGroupSearch} placeholder="Grupo" style={{ width: 190 }}
          value={groupId} aria-label="Filtrar por grupo" onChange={(v) => { setGroupId(v); setGroupSearch(''); }}
          options={groups.data?.items.map((g) => ({ value: g.id, label: g.name }))} />
        <Select allowClear placeholder="Número" style={{ width: 150 }} value={instanceId} aria-label="Filtrar por número"
          onChange={setInstanceId} options={instances.data?.map((i) => ({ value: i.id, label: i.name }))} />
      </Flex>

      {report.isError
        ? <Result status="error" title="Não foi possível carregar o relatório" subTitle={errorMessage(report.error)}
            extra={<Button onClick={() => void report.refetch()}>Tentar de novo</Button>} />
        : !r ? <Card><Skeleton active paragraph={{ rows: 8 }} /></Card>
        : empty ? (
          <Card>
            <Empty image={<BarChartOutlined style={{ fontSize: 48, color: '#94A3B8' }} />} styles={{ image: { height: 56 } }}
              description={filtered ? 'Nenhuma publicação com esses filtros neste período.' : 'Nenhuma publicação neste período.'}>
              {!filtered && <Button type="primary" onClick={() => navigate('/campanhas')}>Ir para Campanhas</Button>}
            </Empty>
          </Card>
        ) : (
          <div style={{ opacity: report.isPlaceholderData ? 0.5 : 1, transition: 'opacity 0.15s' }}>
            <ReportContent report={r} filteredByInstance={Boolean(instanceId)} />
          </div>
        )}
    </>
  );
}

function ReportContent({ report: r, filteredByInstance }: { report: PublicationReport; filteredByInstance: boolean }) {
  const [view, setView] = useState<'chart' | 'table'>('chart');
  const buckets = toBuckets(r.days);
  const rate = successRate(r.totals);
  const peak = r.hours.reduce((a, b) => (b.sent > a.sent ? b : a));
  const diff = r.totals.sent - r.previous.sent;
  const kpis = [
    { title: 'Enviadas', value: number(r.totals.sent), note: diff === 0 ? 'igual ao período anterior'
      : `${number(Math.abs(diff))} a ${diff > 0 ? 'mais' : 'menos'} que no período anterior` },
    { title: 'Envios com sucesso', value: formatRate(rate), note: 'enviadas ÷ (enviadas + falhas)' },
    { title: 'Falharam', value: number(r.totals.failed), note: 'o envio foi tentado e não saiu' },
    { title: 'Canceladas', value: number(r.totals.cancelled), note: 'não chegaram a ser enviadas' },
    { title: 'Grupos alcançados', value: number(r.totals.groupsReached),
      note: r.totals.pending ? `${number(r.totals.pending)} publicação(ões) aguardando` : 'receberam ao menos uma oferta' },
  ];
  const bucketColumns: TableProps<ReportBucket>['columns'] = [
    { title: buckets.length < r.days.length ? 'Semana' : 'Dia', dataIndex: 'title' },
    { title: 'Enviadas', dataIndex: 'sent', align: 'right', render: number },
    { title: 'Canceladas', dataIndex: 'cancelled', align: 'right', render: number },
    { title: 'Falharam', dataIndex: 'failed', align: 'right', render: number },
  ];

  return (
    <Flex vertical gap={24}>
      <Flex wrap gap={16}>
        {kpis.map((k) => (
          <Card key={k.title} size="small" style={{ flex: '1 1 200px' }}>
            <Statistic title={k.title} value={k.value} />
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>{k.note}</Typography.Text>
          </Card>
        ))}
      </Flex>

      {r.days.length > 1 && (
        <Card title={buckets.length < r.days.length ? 'Publicações por semana' : 'Publicações por dia'}
          extra={<Segmented size="small" value={view} onChange={setView} aria-label="Forma de exibição"
            options={[{ value: 'chart', label: 'Gráfico' }, { value: 'table', label: 'Tabela' }]} />}>
          {view === 'chart' ? <><PeriodChart data={buckets} /><div style={{ marginTop: 12 }}><Legend /></div></>
            : <Table rowKey="title" size="small" columns={bucketColumns} dataSource={[...buckets].reverse()}
              pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }} />}
        </Card>
      )}

      <Row gutter={[24, 24]}>
        <Col xs={24} lg={14}>
          <Card title="Horário dos envios" style={{ height: '100%' }}>
            <Typography.Text type="secondary" style={{ display: 'block', marginBottom: 8 }}>
              {peak.sent > 0 ? `Mais envios das ${peak.hour}h às ${(peak.hour + 1) % 24}h (${number(peak.sent)}). Horário de Brasília.`
                : 'Nenhum envio neste período.'}
            </Typography.Text>
            {peak.sent > 0 && <HourChart data={r.hours} />}
          </Card>
        </Col>
        <Col xs={24} lg={10}>
          <Card title="Por que não saíram" style={{ height: '100%' }}>
            {r.reasons.length === 0 ? <Typography.Text type="secondary">Nenhuma falha ou cancelamento neste período.</Typography.Text> : (
              <Flex vertical gap={12}>
                {r.reasons.map((x) => (
                  <Flex key={x.status + x.message} gap={12} align="flex-start">
                    <Typography.Text strong style={{ minWidth: 32, textAlign: 'right' }}>{number(x.count)}</Typography.Text>
                    <div>
                      <Typography.Text style={{ display: 'block' }}>{x.message}</Typography.Text>
                      <Tag color={PUBLICATION_STATUS[x.status].color}>{PUBLICATION_STATUS[x.status].label}</Tag>
                    </div>
                  </Flex>
                ))}
              </Flex>
            )}
          </Card>
        </Col>
      </Row>

      <Card title="Detalhamento">
        <Tabs items={[
          { key: 'groups', label: 'Grupos', children: <Breakdown title="Grupo" rows={r.groups} /> },
          { key: 'campaigns', label: 'Campanhas', children: <Breakdown title="Campanha" rows={r.campaigns} /> },
          { key: 'offers', label: 'Ofertas', children: <Breakdown title="Oferta" rows={r.offers} /> },
          { key: 'instances', label: 'Números', children: <Breakdown title="Número" rows={r.instances}
            note={filteredByInstance ? undefined : 'Publicações canceladas antes do envio não têm número e não aparecem aqui.'} /> },
        ]} />
      </Card>
    </Flex>
  );
}

/** Tabela com barra proporcional de enviadas: compara os itens e mostra os números exatos. */
function Breakdown({ title, rows, note }: { title: string; rows: ReportRow[]; note?: string }) {
  const max = Math.max(1, ...rows.map((x) => x.sent));
  const columns: TableProps<ReportRow>['columns'] = [
    { title, dataIndex: 'name', render: (name: string, x) => (
      <>{name}{!x.id && <Typography.Text type="secondary"> (excluído do cadastro)</Typography.Text>}</>) },
    { title: 'Enviadas', dataIndex: 'sent', width: 280, sorter: (a, b) => a.sent - b.sent, render: (sent: number) => (
      <Flex align="center" gap={8}>
        <div style={{ flex: 1 }}>
          <div style={{ width: `${(sent / max) * 100}%`, height: 10, borderRadius: '0 4px 4px 0', background: '#2563EB' }} />
        </div>
        <span style={{ minWidth: 40, textAlign: 'right' }}>{number(sent)}</span>
      </Flex>
    ) },
    { title: 'Falharam', dataIndex: 'failed', width: 110, align: 'right', sorter: (a, b) => a.failed - b.failed, render: number },
    { title: 'Canceladas', dataIndex: 'cancelled', width: 120, align: 'right', sorter: (a, b) => a.cancelled - b.cancelled, render: number },
    { title: 'Sucesso', key: 'rate', width: 100, align: 'right', render: (_, x) => formatRate(successRate(x)) },
  ];
  return (
    <>
      <Table rowKey={(x) => x.id ?? `excluido:${x.name}`} size="small" columns={columns} dataSource={rows} scroll={{ x: 760 }}
        pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
        locale={{ emptyText: <Empty description="Nada neste período" /> }} />
      {rows.length === 100 && <Typography.Text type="secondary">Mostrando os 100 primeiros.</Typography.Text>}
      {note && <Typography.Text type="secondary" style={{ display: 'block', marginTop: 8, fontSize: 12 }}>{note}</Typography.Text>}
    </>
  );
}
