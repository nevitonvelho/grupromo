import { useState } from 'react';
import { Alert, Button, Card, Empty, Flex, Result, Segmented, Select, Skeleton, Statistic, Table, Tag, Typography } from 'antd';
import type { TableProps } from 'antd';
import { ArrowDownOutlined, ArrowUpOutlined, TeamOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { errorMessage } from '@/shared/api/http';
import { ChangeChart, MembersChart, Sparkline } from './charts';
import { signed, useGroupGrowth, type GroupGrowth, type MemberDay } from './reportsApi';

const PERIODS = [{ value: 7, label: '7 dias' }, { value: 30, label: '30 dias' }, { value: 90, label: '90 dias' }];
const number = (n: number) => n.toLocaleString('pt-BR');

/** Saldo em relação ao tamanho no início do período. */
function percent(members?: number, change?: number): string | undefined {
  const start = (members ?? 0) - (change ?? 0);
  return change == null || start <= 0 ? undefined
    : `${change > 0 ? '+' : ''}${((change / start) * 100).toLocaleString('pt-BR', { maximumFractionDigits: 1 })}%`;
}

function Trend({ change }: { change?: number }) {
  if (change == null) return <Tag>Começando a medir</Tag>;
  if (change > 0) return <Tag color="success" icon={<ArrowUpOutlined />}>Crescendo</Tag>;
  if (change < 0) return <Tag color="error" icon={<ArrowDownOutlined />}>Caindo</Tag>;
  return <Tag>Estável</Tag>;
}

/** Relatórios → Grupos: crescimento dos grupos ativos, no geral ou de um grupo. */
export function GroupsReport() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [period, setPeriod] = useState(30);
  const report = useGroupGrowth(dayjs().subtract(period - 1, 'day').format('YYYY-MM-DD'), dayjs().format('YYYY-MM-DD'));
  const select = (id?: string) => setParams(id ? { aba: 'grupos', grupo: id } : { aba: 'grupos' }, { replace: true });

  if (report.isError) {
    return <Result status="error" title="Não foi possível carregar os grupos" subTitle={errorMessage(report.error)}
      extra={<Button onClick={() => void report.refetch()}>Tentar de novo</Button>} />;
  }
  if (!report.data) return <Card><Skeleton active paragraph={{ rows: 8 }} /></Card>;
  const { groups, days, since } = report.data;
  if (groups.length === 0) {
    return (
      <Card>
        <Empty image={<TeamOutlined style={{ fontSize: 48, color: '#94A3B8' }} />} styles={{ image: { height: 56 } }}
          description="Nenhum grupo ativo. Ative os grupos em que você publica para acompanhar o crescimento deles.">
          <Button type="primary" onClick={() => navigate('/grupos')}>Ir para Grupos</Button>
        </Empty>
      </Card>
    );
  }
  const group = groups.find((g) => g.id === params.get('grupo'));

  return (
    <Flex vertical gap={24} style={{ opacity: report.isPlaceholderData ? 0.5 : 1 }}>
      <Flex wrap gap={12}>
        <Segmented value={period} onChange={setPeriod} options={PERIODS} aria-label="Período" />
        <Select showSearch optionFilterProp="label" style={{ width: 280 }} aria-label="Grupo" value={group?.id ?? ''}
          onChange={(v) => select(v || undefined)}
          options={[{ value: '', label: `Todos os grupos ativos (${groups.length})` }, ...groups.map((g) => ({ value: g.id, label: g.name }))]} />
      </Flex>
      {since && dayjs().diff(dayjs(since), 'day') < 7 && (
        <Alert type="info" showIcon message={`O registro diário começou em ${dayjs(since).format('DD/MM/YYYY')}. Os gráficos ganham um ponto por dia.`} />
      )}
      <Growth days={group?.days ?? days} group={group} groups={groups} />
      <GroupsTable groups={groups} selected={group?.id} onSelect={select} />
    </Flex>
  );
}

function Growth({ days, group, groups }: { days: MemberDay[]; group?: GroupGrowth; groups: GroupGrowth[] }) {
  const [view, setView] = useState<'chart' | 'table'>('chart');
  const changes = days.filter((d) => d.change != null);
  const change = changes.length ? changes.reduce((n, d) => n + d.change!, 0) : undefined;
  const members = group ? group.members : groups.reduce((n, g) => n + (g.members ?? 0), 0);
  const best = changes.reduce<MemberDay | undefined>((a, d) => (d.change! > (a?.change ?? 0) ? d : a), undefined);
  const worst = changes.reduce<MemberDay | undefined>((a, d) => (d.change! < (a?.change ?? 0) ? d : a), undefined);
  const sent = group ? group.sent : groups.reduce((n, g) => n + g.sent, 0);
  const falling = groups.filter((g) => (g.change ?? 0) < 0).length;
  const growing = groups.filter((g) => (g.change ?? 0) > 0).length;
  const day = (d?: MemberDay) => (d ? dayjs(d.date).format('DD/MM') : 'nenhum no período');
  const kpis = [
    { title: 'Participantes', value: members == null ? '—' : number(members), note: group ? 'na última leitura' : 'somando os grupos ativos' },
    { title: 'Saldo do período', value: change == null ? '—' : signed(change),
      note: change == null ? 'precisa de 2 dias de registro' : `entradas menos saídas${percent(members, change) ? ` · ${percent(members, change)}` : ''}` },
    { title: 'Melhor dia', value: best ? signed(best.change!) : '—', note: day(best) },
    { title: 'Pior dia', value: worst ? signed(worst.change!) : '—', note: day(worst) },
    { title: 'Ofertas enviadas', value: number(sent), note: group ? 'neste grupo, no período' : 'nos grupos ativos, no período' },
    ...(group ? [] : [{ title: 'Grupos crescendo', value: `${growing} de ${groups.length}`,
      note: falling ? `${falling} ${falling === 1 ? 'está caindo' : 'estão caindo'}` : 'nenhum caindo' }]),
  ];
  return (
    <>
      <Flex wrap gap={16}>
        {kpis.map((k) => (
          <Card key={k.title} size="small" style={{ flex: '1 1 170px' }}>
            <Statistic title={k.title} value={k.value} />
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>{k.note}</Typography.Text>
          </Card>
        ))}
      </Flex>
      <Card title={group ? `Participantes de ${group.name}` : 'Participantes dos grupos ativos'}
        extra={<Segmented size="small" value={view} onChange={setView} aria-label="Forma de exibição"
          options={[{ value: 'chart', label: 'Gráfico' }, { value: 'table', label: 'Tabela' }]} />}>
        {view === 'chart' ? (
          <>
            <MembersChart data={days} />
            <Typography.Title level={5} style={{ margin: '24px 0 8px' }}>Ganho ou perda por dia</Typography.Title>
            {changes.length ? <ChangeChart data={days} />
              : <Typography.Text type="secondary">Aparece a partir do segundo dia de registro.</Typography.Text>}
          </>
        ) : (
          <Table<MemberDay> rowKey="date" size="small" dataSource={days.filter((d) => d.members != null).reverse()}
            pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }} columns={[
              { title: 'Dia', dataIndex: 'date', render: (d: string) => dayjs(d).format('dddd, DD/MM/YYYY') },
              { title: 'Participantes', dataIndex: 'members', align: 'right', render: number },
              { title: 'Saldo', dataIndex: 'change', align: 'right', render: (n?: number) => (n == null ? '—' : signed(n)) },
            ]} />
        )}
      </Card>
    </>
  );
}

function GroupsTable({ groups, selected, onSelect }: { groups: GroupGrowth[]; selected?: string; onSelect: (id?: string) => void }) {
  const columns: TableProps<GroupGrowth>['columns'] = [
    { title: 'Grupo', dataIndex: 'name', render: (name: string, g) => (
      <Button type="link" style={{ padding: 0, height: 'auto', whiteSpace: 'normal', textAlign: 'left' }}
        aria-label={`Ver gráfico de ${name}`} onClick={() => { onSelect(g.id); window.scrollTo?.({ top: 0, behavior: 'smooth' }); }}>{name}</Button>) },
    { title: 'Situação', key: 'trend', width: 170, render: (_, g) => <Trend change={g.change} /> },
    { title: 'Tendência', key: 'spark', width: 150, render: (_, g) => <Sparkline days={g.days} /> },
    { title: 'Participantes', dataIndex: 'members', width: 130, align: 'right', sorter: (a, b) => (a.members ?? 0) - (b.members ?? 0),
      render: (n?: number) => (n == null ? '—' : number(n)) },
    { title: 'Saldo', dataIndex: 'change', width: 140, align: 'right', sorter: (a, b) => (a.change ?? 0) - (b.change ?? 0),
      render: (n: number | undefined, g) => (n == null ? '—' : <>{signed(n)}{percent(g.members, n) && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}> ({percent(g.members, n)})</Typography.Text>)}</>) },
    { title: 'Ofertas enviadas', dataIndex: 'sent', width: 150, align: 'right', sorter: (a, b) => a.sent - b.sent, render: number },
  ];
  return (
    <Card title="Comparação entre os grupos" extra={selected && <Button size="small" onClick={() => onSelect()}>Ver todos somados</Button>}>
      <Table<GroupGrowth> rowKey="id" size="small" columns={columns} dataSource={groups} scroll={{ x: 900 }}
        onRow={(g) => (g.id === selected ? { style: { background: '#EFF6FF' } } : {})}
        pagination={{ pageSize: 20, hideOnSinglePage: true, showSizeChanger: false }} />
    </Card>
  );
}
