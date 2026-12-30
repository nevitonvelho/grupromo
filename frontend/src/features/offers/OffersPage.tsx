import { useEffect, useState } from 'react';
import {
  Alert, App, Button, Card, Dropdown, Empty, Flex, Input, Result, Segmented, Select, Space, Table, Tabs, Tag, Tooltip, Typography,
} from 'antd';
import type { TableProps } from 'antd';
import {
  CopyOutlined, DeleteOutlined, EditOutlined, EyeOutlined, LinkOutlined, MoreOutlined, PlusOutlined, SearchOutlined, ShoppingOutlined, SyncOutlined,
} from '@ant-design/icons';
import { useMutation } from '@tanstack/react-query';
import dayjs from 'dayjs';
import { useSearchParams } from 'react-router-dom';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import type { ImportedOffer } from '@/features/stores/api/storesApi';
import { StoreSearchDrawer } from '@/features/stores/components/StoreSearchDrawer';
import {
  MARKETPLACES, formatBRL, offerKeys, offersApi, priceFreshness, useInvalidatingMutation, useOffers, useUnavailableCount, type Marketplace,
  type Offer,
  type OfferFilters, type OfferStatus,
} from './api/offersApi';
import { MediaImage } from './components/MediaImage';
import { OfferFormDrawer } from './components/OfferFormDrawer';
import { OfferPreviewModal } from './components/OfferPreviewModal';
import { TemplatesTab } from './components/TemplatesTab';

export function OffersPage() {
  const [tab, setTab] = useState('offers');
  const [creating, setCreating] = useState(false);
  const [searching, setSearching] = useState(false);
  const [imported, setImported] = useState<ImportedOffer>();
  return (
    <>
      <PageHeader title="Ofertas" subtitle="Cadastre as ofertas e personalize o texto das publicações."
        actions={tab === 'offers' && <Space wrap>
          <Button icon={<SearchOutlined />} onClick={() => setSearching(true)}>Buscar nas lojas</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreating(true)}>Nova oferta</Button>
        </Space>} />
      <Tabs activeKey={tab} onChange={setTab} items={[
        { key: 'offers', label: 'Ofertas', children: <OffersTab creating={creating} onCreatingChange={setCreating} /> },
        { key: 'templates', label: 'Modelos de mensagem', children: <TemplatesTab /> },
      ]} />
      {searching && <StoreSearchDrawer onClose={() => setSearching(false)} onImported={setImported} />}
      {/* Abre por cima da busca: ao fechar, os resultados continuam lá para a próxima oferta. */}
      {imported && <OfferFormDrawer key={imported.sourceKey} imported={imported} onClose={() => setImported(undefined)} />}
    </>
  );
}

type StatusView = 'all' | OfferStatus | 'unavailable';

/** Lojas em que o servidor confere preço e disponibilidade. */
/** Pelo link curto do Mercado Livre a conferência não precisa de conta conectada nem do produto vinculado. */
const canCheck = (o: Offer) => o.productUrl.startsWith('https://meli.la/') || (o.sourceKey ? /^(AMAZON|SHOPEE|MERCADO_LIVRE):/.test(o.sourceKey) : o.marketplace === 'AMAZON' || o.marketplace === 'SHOPEE');

function OffersTab({ creating, onCreatingChange }: { creating: boolean; onCreatingChange: (v: boolean) => void }) {
  const { message, modal } = App.useApp();
  const [searchInput, setSearchInput] = useState('');
  const [search, setSearch] = useState('');
  const [marketplace, setMarketplace] = useState<Marketplace>();
  const [params] = useSearchParams();
  const [status, setStatus] = useState<StatusView>(params.get('situacao') === 'indisponiveis' ? 'unavailable' : 'all');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [editing, setEditing] = useState<Offer>();
  const [selected, setSelected] = useState<string[]>([]);
  const [previewing, setPreviewing] = useState<Offer | null>(null);

  useEffect(() => {
    const t = setTimeout(() => { setSearch(searchInput.trim()); setPage(0); setSelected([]); }, 300);
    return () => clearTimeout(t);
  }, [searchInput]);

  const criteria = { search: search || undefined, marketplace,
    ...(status === 'unavailable' ? { unavailable: true } : { status: status === 'all' ? undefined : status }) };
  const filters: OfferFilters = { ...criteria, page, size };
  const unavailable = useUnavailableCount().data ?? 0;
  const offers = useOffers(filters);
  const duplicate = useInvalidatingMutation(offersApi.duplicate, [[...offerKeys.all]]);
  const storeCheck = useInvalidatingMutation(offersApi.storeCheck, [[...offerKeys.all]]);
  const remove = useInvalidatingMutation(offersApi.remove, [[...offerKeys.all]]);

  const removeMany = useInvalidatingMutation(offersApi.removeMany, [[...offerKeys.all]]);
  const selectAll = useMutation({
    mutationFn: () => offersApi.ids(criteria), onSuccess: setSelected, onError: (e) => void message.error(errorMessage(e)),
  });
  // Outro filtro, outra seleção: nada fica marcado fora do que está na tela.
  const refilter = (change: () => void) => { change(); setPage(0); setSelected([]); };
  const total = offers.data?.total ?? 0;
  const storeLabel = MARKETPLACES.find((m) => m.value === marketplace)?.label;

  const confirmRemoveMany = () => {
    const n = selected.length;
    modal.confirm({
      title: n === 1 ? 'Excluir 1 oferta?' : `Excluir ${n} ofertas?`,
      content: 'Elas também saem das campanhas, inclusive o que ainda não foi enviado. O histórico de envios continua. Esta ação não pode ser desfeita.',
      okText: n === 1 ? 'Excluir oferta' : `Excluir ${n} ofertas`, okButtonProps: { danger: true }, cancelText: 'Cancelar',
      onOk: () => removeMany.mutateAsync(selected).then(({ deleted }) => {
        void message.success(deleted === 1 ? '1 oferta excluída' : `${deleted} ofertas excluídas`);
        setSelected([]);
        setPage(0);
      }, (e: unknown) => void message.error(errorMessage(e))),
    });
  };

  if (offers.isError && problemOf(offers.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }

  const filtered = Boolean(search || marketplace || status !== 'all');
  const columns: TableProps<Offer>['columns'] = [
    {
      title: 'Oferta', key: 'offer',
      render: (_, o) => (
        <Flex gap={12} align="center" style={{ minWidth: 260 }}>
          <div style={{ width: 56, height: 56, borderRadius: 8, overflow: 'hidden', flexShrink: 0, background: '#F1F5F9',
            display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#94A3B8',
            ...(o.unavailableReason && { filter: 'grayscale(1)', opacity: 0.5 }) }}>
            {o.imageId ? <MediaImage id={o.imageId} alt={o.title} style={{ width: 56, height: 56 }} /> : <ShoppingOutlined />}
          </div>
          <div style={{ minWidth: 0 }}>
            <Typography.Paragraph strong style={{ margin: 0 }} ellipsis={{ rows: 2, tooltip: o.title }}>{o.title}</Typography.Paragraph>
            <Space size={4} wrap>
              <Tag color={MARKETPLACES.find((m) => m.value === o.marketplace)?.color}>{o.marketplaceLabel}</Tag>
              {o.category && <Typography.Text type="secondary" style={{ fontSize: 12 }}>{o.category}</Typography.Text>}
            </Space>
          </div>
        </Flex>
      ),
    },
    {
      title: 'Preço', key: 'price', width: 170,
      render: (_, o) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          {o.originalPrice != null && <Typography.Text delete type="secondary" style={{ fontSize: 12, display: 'block' }}>
            {formatBRL(o.originalPrice)}</Typography.Text>}
          <Space size={6}>
            <Typography.Text strong>{formatBRL(o.promoPrice)}</Typography.Text>
            {o.discountPercent != null && <Tag color="blue" style={{ marginInlineEnd: 0 }}>-{o.discountPercent}%</Tag>}
          </Space>
          <PriceFreshness offer={o} />
        </div>
      ),
    },
    {
      title: 'Cupom', key: 'coupon', width: 120,
      render: (_, o) => (o.coupon ? <Typography.Text code copyable={{ text: o.coupon }}>{o.coupon}</Typography.Text> : '—'),
    },
    {
      title: 'Situação', key: 'status', width: 170,
      render: (_, o) => (o.unavailableReason ? (
        <>
          <Tag color="error">Indisponível na loja</Tag>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>{o.unavailableReason} Não é mais enviada.</Typography.Text>
        </>
      ) : o.status === 'ACTIVE' ? <Tag color="success">Ativa</Tag> : <Tag>Inativa</Tag>),
    },
    {
      title: 'Criada em', key: 'created', width: 130,
      render: (_, o) => <Typography.Text type="secondary">{dayjs(o.createdAt).format('DD/MM/YYYY')}</Typography.Text>,
    },
    {
      key: 'actions', width: 100, align: 'right',
      render: (_, o) => (
        <Space size={0}>
          <Tooltip title="Prévia da mensagem">
            <Button type="text" icon={<EyeOutlined />} aria-label={`Prévia de ${o.title}`} onClick={() => setPreviewing(o)} />
          </Tooltip>
          <Dropdown trigger={['click']} menu={{ items: [
            { key: 'edit', icon: <EditOutlined />, label: 'Editar', onClick: () => setEditing(o) },
            { key: 'dup', icon: <CopyOutlined />, label: 'Duplicar', onClick: () => duplicate.mutate(o.id, {
              onSuccess: (copy) => { message.success('Oferta duplicada'); setEditing(copy); },
              onError: (e) => void message.error(errorMessage(e)),
            }) },
            ...(canCheck(o) ? [{ key: 'check', icon: <SyncOutlined />, label: 'Conferir na loja agora', disabled: storeCheck.isPending,
              onClick: () => storeCheck.mutate(o.id, {
                onSuccess: (r) => void (r.unavailableReason ? message.warning(r.unavailableReason)
                  : message.success(`Disponível por ${formatBRL(r.promoPrice)}`)),
                onError: (e) => void message.error(errorMessage(e)),
              }) }] : []),
            { key: 'open', icon: <LinkOutlined />, label: <a href={o.productUrl} target="_blank" rel="noopener noreferrer nofollow">Abrir link</a> },
            { type: 'divider' },
            { key: 'delete', danger: true, icon: <DeleteOutlined />, label: 'Excluir', onClick: () => modal.confirm({
              title: `Excluir “${o.title}”?`, content: 'Esta ação não pode ser desfeita.', okText: 'Excluir',
              okButtonProps: { danger: true }, cancelText: 'Cancelar',
              onOk: () => remove.mutateAsync(o.id).then(() => {
                setSelected((s) => s.filter((id) => id !== o.id));
                void message.success('Oferta excluída');
              },
                (e: unknown) => void message.error(errorMessage(e))),
            }) },
          ] }}>
            <Button type="text" icon={<MoreOutlined />} aria-label={`Ações de ${o.title}`} />
          </Dropdown>
        </Space>
      ),
    },
  ];

  const empty = offers.isSuccess && offers.data.total === 0 && !filtered;

  return (
    <>
      {empty ? (
        <Card>
          <Empty image={<ShoppingOutlined style={{ fontSize: 56, color: '#2563EB' }} />} styles={{ image: { height: 64 } }}
            description={<>
              <div style={{ fontWeight: 600, fontSize: 16, color: '#111827' }}>Cadastre sua primeira oferta</div>
              <div style={{ maxWidth: 440, margin: '4px auto 0' }}>
                Cole o link do produto, informe o preço e envie uma imagem. A prévia mostra como a mensagem vai chegar nos grupos.
              </div>
            </>}>
            <Button type="primary" size="large" icon={<PlusOutlined />} onClick={() => onCreatingChange(true)}>Nova oferta</Button>
          </Empty>
        </Card>
      ) : (
        <Card styles={{ body: { padding: 0 } }}>
          <Flex gap={12} wrap justify="space-between" style={{ padding: 16 }}>
            <Space wrap>
              <Input.Search allowClear placeholder="Pesquisar por título, cupom ou categoria" style={{ width: 320 }}
                value={searchInput} onChange={(e) => setSearchInput(e.target.value)} />
              <Select allowClear placeholder="Todas as lojas" style={{ width: 180 }} value={marketplace}
                onChange={(v) => refilter(() => setMarketplace(v))}
                options={MARKETPLACES.map((m) => ({ value: m.value, label: m.label }))} />
            </Space>
            <Segmented<StatusView> value={status} onChange={(v) => refilter(() => setStatus(v))}
              options={[{ value: 'all', label: 'Todas' }, { value: 'ACTIVE', label: 'Ativas' }, { value: 'INACTIVE', label: 'Inativas' },
                ...(unavailable > 0 || status === 'unavailable' ? [{ value: 'unavailable' as const, label: `Indisponíveis (${unavailable})` }] : [])]} />
          </Flex>
          {unavailable > 0 && <Alert type="warning" showIcon style={{ margin: '0 16px 16px' }}
            message={unavailable === 1 ? '1 oferta saiu das campanhas: o produto acabou na loja.'
              : `${unavailable} ofertas saíram das campanhas: os produtos acabaram na loja.`}
            description="Elas não são mais enviadas; a próxima da fila vai no lugar. Se o produto voltar, use “Conferir na loja agora” no menu da oferta."
            action={status !== 'unavailable' && <Button size="small" onClick={() => refilter(() => setStatus('unavailable'))}>Ver ofertas</Button>} />}
          {selected.length > 0 && (
            <Flex gap={8} wrap align="center" style={{ padding: '8px 16px', background: '#EFF6FF', borderTop: '1px solid #E5E7EB' }}>
              <Typography.Text strong style={{ marginRight: 8 }}>
                {selected.length} {selected.length === 1 ? 'selecionada' : 'selecionadas'}
              </Typography.Text>
              {total > selected.length && total <= 2000 && (
                <Button size="small" loading={selectAll.isPending} onClick={() => selectAll.mutate()}>
                  Selecionar todas as {total}{storeLabel ? ` da loja ${storeLabel}` : filtered ? ' deste filtro' : ''}</Button>
              )}
              <Button size="small" danger icon={<DeleteOutlined />} onClick={confirmRemoveMany}>Excluir selecionadas</Button>
              <Button size="small" type="link" onClick={() => setSelected([])}>Limpar seleção</Button>
            </Flex>
          )}
          {offers.isError ? (
            <Alert type="error" showIcon style={{ margin: 16 }} message="Não foi possível carregar as ofertas"
              description={errorMessage(offers.error)} action={<Button onClick={() => void offers.refetch()}>Tentar novamente</Button>} />
          ) : (
            <Table<Offer> rowKey="id" columns={columns} dataSource={offers.data?.items} scroll={{ x: 1000 }} tableLayout="fixed"
              loading={offers.isPending || (offers.isFetching && offers.isPlaceholderData)}
              locale={{ emptyText: 'Nenhuma oferta encontrada com esses filtros.' }}
              rowSelection={{ selectedRowKeys: selected, preserveSelectedRowKeys: true, columnWidth: 48,
                onChange: (keys) => setSelected(keys as string[]) }}
              onRow={(o) => ({ onDoubleClick: () => setEditing(o) })}
              pagination={{
                current: page + 1, pageSize: size, total: offers.data?.total ?? 0, showSizeChanger: true,
                pageSizeOptions: [20, 50, 100], showTotal: (t) => `${t} ${t === 1 ? 'oferta' : 'ofertas'}`,
                onChange: (p, s) => { setPage(s !== size ? 0 : p - 1); setSize(s); }, style: { paddingInline: 16 },
              }} />
          )}
        </Card>
      )}

      {(creating || editing !== undefined) && <OfferFormDrawer key={editing?.id ?? 'new'} offer={editing}
        onClose={() => { onCreatingChange(false); setEditing(undefined); }} />}
      <OfferPreviewModal offer={previewing} onClose={() => setPreviewing(null)} />
    </>
  );
}

/** "Preço conferido há 3 h" para ofertas ligadas à loja; em laranja quando passa de 24 h. */
function PriceFreshness({ offer }: { offer: Offer }) {
  const f = priceFreshness(offer);
  if (!f) return null;
  return (
    <Typography.Text type={f.stale ? 'warning' : 'secondary'} style={{ fontSize: 11, display: 'block' }}>
      {f.label}
    </Typography.Text>
  );
}
