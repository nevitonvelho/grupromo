import { useState } from 'react';
import {
  Alert, App, Button, Card, Col, DatePicker, Drawer, Dropdown, Empty, Flex, Form, Input, InputNumber, Row, Segmented, Select, Space, Switch,
  Table, Tag, Tooltip, Typography, Upload,
} from 'antd';
import type { TableProps } from 'antd';
import {
  CopyOutlined, DeleteOutlined, EditOutlined, EyeOutlined, LinkOutlined, MoreOutlined, PlusOutlined, TagOutlined, UploadOutlined,
} from '@ant-design/icons';
import dayjs, { type Dayjs } from 'dayjs';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import {
  MARKETPLACES, detectMarketplace, formatBRL, offerKeys, offersApi, useInvalidatingMutation, useOffers, usePreview, useTemplates,
  type CouponInput, type Marketplace, type Offer, type OfferStatus,
} from './api/offersApi';
import { MediaImage } from './components/MediaImage';
import { MessagePreview } from './components/MessagePreview';
import { OfferPreviewModal } from './components/OfferPreviewModal';
import { normalizeImage } from './components/normalizeImage';

/** Cupons das lojas, para usar nas campanhas junto com as ofertas ou sozinhos. */
export function CouponsPage() {
  const { message, modal } = App.useApp();
  const [searchInput, setSearchInput] = useState('');
  const search = useDebouncedValue(searchInput.trim(), 300);
  const [status, setStatus] = useState<'all' | OfferStatus>('all');
  const [page, setPage] = useState(0);
  const [editing, setEditing] = useState<Offer | 'new'>();
  const [previewing, setPreviewing] = useState<Offer | null>(null);
  const coupons = useOffers({ coupons: true, search: search || undefined, status: status === 'all' ? undefined : status, page, size: 20 });
  const duplicate = useInvalidatingMutation(offersApi.duplicate, [[...offerKeys.all]]);
  const remove = useInvalidatingMutation(offersApi.remove, [[...offerKeys.all]]);
  const onError = (e: unknown) => void message.error(errorMessage(e));

  const columns: TableProps<Offer>['columns'] = [
    {
      title: 'Cupom', key: 'title',
      render: (_, o) => (
        <div style={{ minWidth: 220 }}>
          <Typography.Text strong style={{ display: 'block' }}>{o.title}</Typography.Text>
          <Tag color={MARKETPLACES.find((m) => m.value === o.marketplace)?.color}>{o.marketplaceLabel}</Tag>
        </div>
      ),
    },
    {
      title: 'Código', key: 'code', width: 170,
      render: (_, o) => (o.coupon ? <Typography.Text code copyable={{ text: o.coupon }}>{o.coupon}</Typography.Text>
        : <Typography.Text type="secondary">Pelo link</Typography.Text>),
    },
    { title: 'Compra mínima', key: 'min', width: 140, render: (_, o) => formatBRL(o.minPurchase) || '—' },
    { title: 'Validade', key: 'until', width: 160, render: (_, o) => (o.validUntil ? dayjs(o.validUntil).format('DD/MM/YYYY HH:mm') : 'Sem data') },
    {
      title: 'Situação', key: 'status', width: 120,
      render: (_, o) => (o.unavailableReason ? <Tag color="error">Vencido</Tag> : o.status === 'ACTIVE' ? <Tag color="success">Ativo</Tag> : <Tag>Inativo</Tag>),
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
            { key: 'dup', icon: <CopyOutlined />, label: 'Duplicar', onClick: () => duplicate.mutate(o.id, { onSuccess: setEditing, onError }) },
            { key: 'open', icon: <LinkOutlined />, label: <a href={o.productUrl} target="_blank" rel="noopener noreferrer nofollow">Abrir link</a> },
            { type: 'divider' },
            { key: 'delete', danger: true, icon: <DeleteOutlined />, label: 'Excluir', onClick: () => modal.confirm({
              title: `Excluir “${o.title}”?`, content: 'O cupom também sai das campanhas. Esta ação não pode ser desfeita.', okText: 'Excluir',
              okButtonProps: { danger: true }, cancelText: 'Cancelar',
              onOk: () => remove.mutateAsync(o.id).then(() => void message.success('Cupom excluído'), onError),
            }) },
          ] }}>
            <Button type="text" icon={<MoreOutlined />} aria-label={`Ações de ${o.title}`} />
          </Dropdown>
        </Space>
      ),
    },
  ];
  const empty = coupons.isSuccess && coupons.data.total === 0 && !search && status === 'all';
  const add = <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing('new')}>Novo cupom</Button>;

  return (
    <>
      <PageHeader title="Cupons" subtitle="Cadastre cupons das lojas e escolha quais entram em cada campanha." actions={add} />
      {coupons.isError ? (
        <Alert type="error" showIcon message="Não foi possível carregar os cupons" description={errorMessage(coupons.error)}
          action={<Button onClick={() => void coupons.refetch()}>Tentar novamente</Button>} />
      ) : empty ? (
        <Card>
          <Empty image={<TagOutlined style={{ fontSize: 56, color: '#2563EB' }} />} styles={{ image: { height: 64 } }}
            description="Cadastre o código, o desconto e a validade. Depois, em Campanhas, escolha a aba Cupons no passo das ofertas." />
        </Card>
      ) : (
        <Card styles={{ body: { padding: 0 } }}>
          <Flex gap={12} wrap justify="space-between" style={{ padding: 16 }}>
            <Input.Search allowClear placeholder="Pesquisar por desconto ou código" style={{ width: 320 }} value={searchInput}
              onChange={(e) => { setSearchInput(e.target.value); setPage(0); }} />
            <Segmented<'all' | OfferStatus> value={status} onChange={(v) => { setStatus(v); setPage(0); }}
              options={[{ value: 'all', label: 'Todos' }, { value: 'ACTIVE', label: 'Ativos' }, { value: 'INACTIVE', label: 'Inativos' }]} />
          </Flex>
          <Table<Offer> rowKey="id" columns={columns} dataSource={coupons.data?.items} loading={coupons.isFetching} scroll={{ x: 900 }}
            locale={{ emptyText: 'Nenhum cupom encontrado com esses filtros.' }}
            pagination={{ current: page + 1, pageSize: 20, total: coupons.data?.total ?? 0, showSizeChanger: false,
              onChange: (p) => setPage(p - 1), style: { paddingInline: 16 } }} />
        </Card>
      )}
      {editing && <CouponDrawer key={editing === 'new' ? 'new' : editing.id} coupon={editing === 'new' ? undefined : editing}
        onClose={() => setEditing(undefined)} />}
      <OfferPreviewModal offer={previewing} onClose={() => setPreviewing(null)} />
    </>
  );
}

interface CouponForm {
  productUrl: string;
  title: string;
  coupon?: string;
  marketplace?: Marketplace;
  minPurchase?: number | null;
  validUntil?: Dayjs | null;
  description?: string;
  active: boolean;
}

const opt = (s?: string) => s?.trim() || undefined;

function CouponDrawer({ coupon, onClose }: { coupon?: Offer; onClose: () => void }) {
  const { message } = App.useApp();
  const [form] = Form.useForm<CouponForm>();
  const [imageId, setImageId] = useState(coupon?.imageId);
  const [uploading, setUploading] = useState(false);
  const values = Form.useWatch([], form) as Partial<CouponForm> | undefined;
  const templates = useTemplates();
  const templateId = templates.data?.find((t) => t.isDefault)?.id;
  const save = useInvalidatingMutation(
    (input: CouponInput) => (coupon ? offersApi.updateCoupon(coupon.id, input) : offersApi.createCoupon(input)), [[...offerKeys.all]]);
  const preview = usePreview(templateId ? { templateId, offer: {
    title: values?.title, coupon: values?.coupon, productUrl: values?.productUrl, marketplace: values?.marketplace, description: values?.description,
    minPurchase: values?.minPurchase ?? undefined, validUntil: values?.validUntil?.toISOString(), couponDeal: true, hasImage: Boolean(imageId),
  } } : null);

  const upload = async (file: File) => {
    setUploading(true);
    try {
      const { blob, name } = await normalizeImage(file);
      setImageId((await offersApi.uploadImage(blob, name)).id);
    } catch (e) {
      message.error(e instanceof Error && !problemOf(e) ? e.message : errorMessage(e, 'Não foi possível enviar a imagem.'));
    } finally {
      setUploading(false);
    }
  };

  const submit = (v: CouponForm) => save.mutate({
    title: v.title.trim(), coupon: opt(v.coupon), productUrl: v.productUrl.trim(), marketplace: v.marketplace,
    minPurchase: v.minPurchase ?? undefined, validUntil: v.validUntil?.toISOString(), description: opt(v.description), imageId,
    status: v.active ? 'ACTIVE' : 'INACTIVE',
  }, {
    onSuccess: () => { message.success(coupon ? 'Cupom atualizado' : 'Cupom cadastrado'); onClose(); },
    onError: (e) => {
      const p = problemOf(e);
      if (p?.code === 'coupon-expired') form.setFields([{ name: 'validUntil', errors: [p.detail ?? 'A validade já passou.'] }]);
      else if (p?.code === 'invalid-url') form.setFields([{ name: 'productUrl', errors: [p.detail ?? 'Link inválido.'] }]);
      else message.error(errorMessage(e));
    },
  });

  return (
    <Drawer open onClose={onClose} title={coupon ? 'Editar cupom' : 'Novo cupom'} width="min(960px, 100vw)" destroyOnHidden
      extra={<Space>
        <Button onClick={onClose}>Cancelar</Button>
        <Button type="primary" loading={save.isPending} disabled={uploading} onClick={() => form.submit()}>{coupon ? 'Salvar' : 'Cadastrar cupom'}</Button>
      </Space>}>
      <Row gutter={32}>
        <Col xs={24} lg={14}>
          <Form<CouponForm> form={form} layout="vertical" onFinish={submit} initialValues={coupon ? {
            productUrl: coupon.productUrl, title: coupon.title, coupon: coupon.coupon, marketplace: coupon.marketplace,
            minPurchase: coupon.minPurchase, validUntil: coupon.validUntil ? dayjs(coupon.validUntil) : undefined,
            description: coupon.description, active: coupon.status === 'ACTIVE',
          } : { active: true }}>
            <Form.Item name="title" label="Desconto" extra="Aparece em destaque na mensagem."
              rules={[{ required: true, whitespace: true, message: 'Informe o desconto' }]}>
              <Input placeholder="Ex.: R$ 20 OFF em eletrônicos" maxLength={160} autoFocus={!coupon} />
            </Form.Item>
            <Form.Item name="coupon" label="Código" extra="Deixe vazio se o cupom é ativado pelo link.">
              <Input placeholder="Ex.: CASA20" maxLength={60} />
            </Form.Item>
            <Form.Item name="productUrl" label="Link" extra="Use o seu link de afiliado da página do cupom ou da loja: ele é enviado como está."
              rules={[{ required: true, message: 'Informe o link' },
                { pattern: /^\s*https?:\/\/[^\s/]+\.\S+\s*$/i, message: 'Informe um link completo, começando com https://' }]}>
              <Input prefix={<LinkOutlined />} placeholder="https://..." maxLength={2048} onChange={(e) => {
                const store = detectMarketplace(e.target.value);
                if (store && !form.isFieldTouched('marketplace')) form.setFieldValue('marketplace', store);
              }} />
            </Form.Item>
            <Row gutter={16}>
              <Col xs={24} sm={12}><Form.Item name="marketplace" label="Loja" rules={[{ required: true, message: 'Escolha a loja' }]}>
                <Select placeholder="Escolha" options={MARKETPLACES.map((m) => ({ value: m.value, label: m.label }))} /></Form.Item></Col>
              <Col xs={24} sm={12}><Form.Item name="minPurchase" label="Compra mínima">
                <InputNumber<number> style={{ width: '100%' }} prefix="R$" min={0.01} max={9_999_999_999.99} precision={2} decimalSeparator=","
                  placeholder="Opcional" /></Form.Item></Col>
            </Row>
            <Form.Item name="validUntil" label="Válido até" extra="Depois disso o cupom sai das campanhas sozinho. Sem data, só sai quando você desativar.">
              <DatePicker showTime={{ format: 'HH:mm', defaultOpenValue: dayjs().endOf('day') }} format="DD/MM/YYYY HH:mm" style={{ width: '100%' }}
                placeholder="Opcional" disabledDate={(d) => d.isBefore(dayjs().startOf('day'))} />
            </Form.Item>
            <Form.Item name="description" label="Regras ou observações">
              <Input.TextArea rows={2} maxLength={500} placeholder="Opcional. Ex.: um uso por conta" />
            </Form.Item>
            <Form.Item label="Imagem">
              <Space>
                {imageId && <MediaImage id={imageId} alt="Imagem do cupom" style={{ width: 56, height: 56 }} />}
                <Upload accept="image/*" showUploadList={false} beforeUpload={(file) => { void upload(file); return false; }}>
                  <Button icon={<UploadOutlined />} loading={uploading}>{imageId ? 'Trocar imagem' : 'Enviar imagem'}</Button>
                </Upload>
                {imageId && <Button type="text" danger icon={<DeleteOutlined />} aria-label="Remover imagem" onClick={() => setImageId(undefined)} />}
              </Space>
            </Form.Item>
            <Form.Item name="active" label="Ativo" valuePropName="checked" extra="Só cupons ativos entram nas campanhas."><Switch /></Form.Item>
          </Form>
        </Col>
        <Col xs={24} lg={10}>
          <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>Prévia da mensagem</Typography.Text>
          <MessagePreview preview={preview.data} loading={preview.isFetching} error={preview.isError ? errorMessage(preview.error) : undefined}
            image={imageId ? <MediaImage id={imageId} alt="Imagem do cupom" style={{ width: '100%' }} /> : undefined} />
        </Col>
      </Row>
    </Drawer>
  );
}
