import type { ReactNode } from 'react';
import { App, Button, Empty, Flex, Pagination, Table, Tag, Tooltip, Typography } from 'antd';
import type { TableProps } from 'antd';
import { CloseCircleOutlined, ShoppingOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { MediaImage } from '@/features/offers/components/MediaImage';
import { errorMessage } from '@/shared/api/http';
import { campaignsApi, useCampaignMutation, type Publication, type PublicationPage } from '../api/campaignsApi';
import { PUBLICATION_STATUS } from './statusMeta';

interface Props {
  data?: PublicationPage;
  loading: boolean;
  page: number;
  size: number;
  onPage: (page: number, size: number) => void;
  showCampaign?: boolean;
  emptyText?: string;
}

interface DayRow {
  id: string;
  label: string;
}
type TableRow = Publication | DayRow;
const isDay = (row: TableRow): row is DayRow => 'label' in row;

/** Data do envio; nas que não saíram, o horário previsto (mesma ordem usada pela API). */
const publicationDate = (p: Publication) => dayjs(p.sentAt ?? p.dueAt);

function dayLabel(d: dayjs.Dayjs): string {
  const date = d.format('dddd, DD/MM/YYYY');
  if (d.isSame(dayjs(), 'day')) return `Hoje · ${date}`;
  if (d.isSame(dayjs().subtract(1, 'day'), 'day')) return `Ontem · ${date}`;
  return date.charAt(0).toUpperCase() + date.slice(1);
}

/** Insere uma linha de título antes das publicações de cada dia. */
function withDays(items: Publication[]): TableRow[] {
  const rows: TableRow[] = [];
  let current = '';
  for (const p of items) {
    const at = publicationDate(p);
    const key = at.format('YYYY-MM-DD');
    if (key !== current) {
      current = key;
      rows.push({ id: `dia:${key}`, label: dayLabel(at) });
    }
    rows.push(p);
  }
  return rows;
}

/** Tabela de publicações (histórico e detalhe da campanha). */
export function PublicationsTable({ data, loading, page, size, onPage, showCampaign, emptyText }: Props) {
  const { message, modal } = App.useApp();
  const cancel = useCampaignMutation(campaignsApi.cancelPublication);

  const rows = withDays(data?.items ?? []);
  // A linha do dia ocupa a tabela inteira.
  const spanned = (row: TableRow) => ({ colSpan: isDay(row) ? 0 : 1 });
  const cell = (render: (p: Publication) => ReactNode) => (_: unknown, row: TableRow) => (isDay(row) ? null : render(row));

  const columns: TableProps<TableRow>['columns'] = [
    {
      title: 'Hora', key: 'when', width: 76, onCell: (row) => ({ colSpan: isDay(row) ? 5 : 1 }),
      render: (_, row) => (isDay(row)
        ? <Typography.Text strong style={{ fontSize: 13 }}>{row.label}</Typography.Text>
        : <Tooltip title={`${row.sentAt ? 'Enviada em' : 'Prevista para'} ${publicationDate(row).format('DD/MM/YYYY HH:mm:ss')}`}>
            <Typography.Text type={row.sentAt ? undefined : 'secondary'}>{publicationDate(row).format('HH:mm')}</Typography.Text>
          </Tooltip>),
    },
    {
      title: 'Oferta', key: 'offer', onCell: spanned,
      render: cell((p) => (
        <Flex gap={12} align="center">
          <div style={{ width: 40, height: 40, borderRadius: 6, overflow: 'hidden', flexShrink: 0, background: '#F1F5F9',
            display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#94A3B8' }}>
            {p.offerImageId ? <MediaImage id={p.offerImageId} alt="" style={{ width: 40, height: 40 }} /> : <ShoppingOutlined />}
          </div>
          <div style={{ minWidth: 0, flex: 1 }}>
            <Typography.Text ellipsis={{ tooltip: p.offerTitle }} style={{ display: 'block' }}>{p.offerTitle}</Typography.Text>
            {showCampaign && <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 12 }}>{p.campaignName}</Typography.Text>}
          </div>
        </Flex>
      )),
    },
    {
      title: 'Grupo', key: 'group', width: 200, onCell: spanned,
      render: cell((p) => (
        <>
          <Typography.Text ellipsis={{ tooltip: p.groupName }} style={{ display: 'block' }}>{p.groupName}</Typography.Text>
          {p.instanceName && <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 12 }}>por {p.instanceName}</Typography.Text>}
        </>
      )),
    },
    {
      title: 'Situação', key: 'status', width: 300, onCell: spanned,
      render: cell((p) => {
        const meta = PUBLICATION_STATUS[p.status];
        return (
          <>
            <Tag color={meta.color}>{meta.label}</Tag>
            {p.attempts > 1 && <Typography.Text type="secondary" style={{ fontSize: 12 }}>{p.attempts} tentativas</Typography.Text>}
            {p.errorMessage && (
              <Typography.Paragraph type={p.status === 'FAILED' ? 'danger' : 'secondary'} style={{ fontSize: 12, margin: '4px 0 0' }}
                ellipsis={{ rows: 2, tooltip: p.errorMessage }}>
                {p.errorMessage}
              </Typography.Paragraph>
            )}
          </>
        );
      }),
    },
    {
      key: 'actions', width: 56, align: 'right', onCell: spanned,
      render: cell((p) => p.status === 'PENDING' && (
        <Tooltip title="Cancelar esta publicação">
          <Button type="text" danger icon={<CloseCircleOutlined />} aria-label="Cancelar publicação"
            onClick={() => modal.confirm({
              title: 'Cancelar esta publicação?',
              content: `A oferta “${p.offerTitle}” não será enviada ao grupo “${p.groupName}”.`,
              okText: 'Cancelar publicação', okButtonProps: { danger: true }, cancelText: 'Voltar',
              onOk: () => cancel.mutateAsync(p.id).then(
                () => void message.success('Publicação cancelada'),
                (e: unknown) => void message.error(errorMessage(e))),
            })} />
        </Tooltip>
      )),
    },
  ];

  // Paginação à parte: as linhas de dia não contam como itens da página.
  return (
    <>
      <Table rowKey="id" size="small" columns={columns} dataSource={rows} loading={loading} pagination={false}
        tableLayout="fixed" scroll={{ x: 860 }} onRow={(row) => (isDay(row) ? { style: { background: '#F8FAFC' } } : {})}
        locale={{ emptyText: <Empty description={emptyText ?? 'Nenhuma publicação'} /> }} />
      {Boolean(data?.total) && (
        <Pagination align="end" style={{ marginTop: 16 }} current={page + 1} pageSize={size} total={data?.total}
          showSizeChanger pageSizeOptions={[20, 50, 100]} onChange={(p, s) => onPage(s !== size ? 0 : p - 1, s)}
          showTotal={(t) => `${t.toLocaleString('pt-BR')} publicação(ões)`} />
      )}
    </>
  );
}
