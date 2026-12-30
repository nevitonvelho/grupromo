import { useEffect, useState } from 'react';
import {
  Alert, App, AutoComplete, Button, Col, Drawer, Flex, Form, Input, InputNumber, Row, Select, Space, Switch, Tag, Typography, Upload,
} from 'antd';
import { DeleteOutlined, LinkOutlined, UploadOutlined } from '@ant-design/icons';
import { zodResolver } from '@hookform/resolvers/zod';
import { Controller, useForm, useWatch, type Control, type FieldPath } from 'react-hook-form';
import { z } from 'zod';
import type { ReactNode } from 'react';
import type { ImportedOffer } from '@/features/stores/api/storesApi';
import { imageFormatStyle, useTenantSettings } from '@/features/settings/api/settingsApi';
import { errorMessage, problemOf } from '@/shared/api/http';
import {
  MARKETPLACES, detectMarketplace, discountOf, offerKeys, offersApi, useCategories, useInvalidatingMutation, usePreview,
  useTemplates, type Marketplace, type Offer, type OfferInput,
} from '../api/offersApi';
import { MediaImage } from './MediaImage';
import { MessagePreview } from './MessagePreview';
import { normalizeImage } from './normalizeImage';

const money = z.number({ error: 'Informe um valor' }).positive('Informe um valor maior que zero').max(9_999_999_999.99, 'Valor muito alto');

const schema = z.object({
  productUrl: z.string().trim().min(1, 'Informe o link do produto').max(2048, 'Link muito longo')
    .regex(/^https?:\/\/[^\s/]+\.[^\s]+$/i, 'Informe um link completo, começando com https://'),
  title: z.string().trim().min(1, 'Informe o título').max(160, 'Use no máximo 160 caracteres'),
  originalPrice: money.optional(),
  promoPrice: money,
  coupon: z.string().trim().max(60, 'Use no máximo 60 caracteres').optional(),
  marketplace: z.enum(MARKETPLACES.map((m) => m.value) as [Marketplace, ...Marketplace[]]),
  category: z.string().trim().max(60, 'Use no máximo 60 caracteres').optional(),
  description: z.string().trim().max(2000, 'Use no máximo 2000 caracteres').optional(),
  imageId: z.string().optional(),
  active: z.boolean(),
}).refine((v) => v.originalPrice == null || v.promoPrice < v.originalPrice, {
  path: ['originalPrice'], message: 'O preço antes do desconto precisa ser maior que o preço atual',
});
type OfferForm = z.infer<typeof schema>;

const EMPTY: OfferForm = {
  productUrl: '', title: '', originalPrice: undefined, promoPrice: undefined as unknown as number, coupon: '',
  marketplace: 'OTHER', category: '', description: '', imageId: undefined, active: true,
};

function toForm(o: Offer): OfferForm {
  return {
    productUrl: o.productUrl, title: o.title, originalPrice: o.originalPrice, promoPrice: o.promoPrice as number, coupon: o.coupon ?? '',
    marketplace: o.marketplace, category: o.category ?? '', description: o.description ?? '', imageId: o.imageId,
    active: o.status === 'ACTIVE',
  };
}

function fromImported(i: ImportedOffer): OfferForm {
  return {
    ...EMPTY, productUrl: i.productUrl, title: i.title, originalPrice: i.originalPrice,
    promoPrice: i.promoPrice as unknown as number, marketplace: i.marketplace, imageId: i.imageId,
  };
}

function toInput(v: OfferForm, imported?: ImportedOffer): OfferInput {
  const opt = (s?: string) => (s && s.trim() ? s.trim() : undefined);
  return {
    productUrl: v.productUrl.trim(), title: v.title.trim(), originalPrice: v.originalPrice, promoPrice: v.promoPrice,
    coupon: opt(v.coupon), marketplace: v.marketplace, category: opt(v.category), description: opt(v.description),
    imageId: v.imageId, status: v.active ? 'ACTIVE' : 'INACTIVE',
    // Se o link foi trocado, a oferta já não é do produto importado.
    ...(imported && imported.productUrl === v.productUrl.trim() ? { sourceKey: imported.sourceKey, sourceUrl: imported.sourceUrl } : {}),
  };
}

/** Montado apenas enquanto aberto; o formulário começa com a oferta recebida. */
interface Props {
  /** Oferta em edição; ausente = nova oferta. */
  offer?: Offer;
  /** Produto trazido da busca nas lojas, para revisar e cadastrar. */
  imported?: ImportedOffer;
  onClose: () => void;
}

export function OfferFormDrawer({ offer, imported, onClose }: Props) {
  const { message } = App.useApp();
  const settings = useTenantSettings();
  const { control, handleSubmit, setValue, setError, getFieldState } = useForm<OfferForm>({
    resolver: zodResolver(schema), defaultValues: offer ? toForm(offer) : imported ? fromImported(imported) : EMPTY, mode: 'onTouched',
  });
  const values = useWatch({ control });
  const [localImage, setLocalImage] = useState<string>();
  const [uploading, setUploading] = useState(false);
  const [templateId, setTemplateId] = useState<string>();
  const [formError, setFormError] = useState<string>();
  const categories = useCategories();
  const templates = useTemplates();

  useEffect(() => () => { if (localImage) URL.revokeObjectURL(localImage); }, [localImage]);

  const save = useInvalidatingMutation(
    (input: OfferInput) => (offer ? offersApi.update(offer.id, input) : offersApi.create(input)),
    [[...offerKeys.all]],
  );

  const effectiveTemplate = templateId ?? templates.data?.find((t) => t.isDefault)?.id;
  const preview = usePreview(effectiveTemplate ? {
    templateId: effectiveTemplate,
    offer: {
      title: values.title, description: values.description, originalPrice: values.originalPrice,
      promoPrice: values.promoPrice, coupon: values.coupon, productUrl: values.productUrl,
      marketplace: values.marketplace, category: values.category, hasImage: Boolean(values.imageId),
    },
  } : null);

  const onUrlChange = (url: string) => {
    // Sugere a loja pelo link, a menos que o usuário já tenha escolhido outra.
    if (!getFieldState('marketplace').isDirty) {
      const detected = detectMarketplace(url);
      if (detected) setValue('marketplace', detected);
    }
  };

  const upload = async (file: File) => {
    setUploading(true);
    try {
      const { blob, name } = await normalizeImage(file);
      const media = await offersApi.uploadImage(blob, name);
      setLocalImage(URL.createObjectURL(blob));
      setValue('imageId', media.id, { shouldDirty: true });
    } catch (e) {
      message.error(e instanceof Error && !problemOf(e) ? e.message : errorMessage(e, 'Não foi possível enviar a imagem.'));
    } finally {
      setUploading(false);
    }
  };

  const submit = handleSubmit((v) => {
    setFormError(undefined);
    save.mutate(toInput(v, imported), {
      onSuccess: () => {
        message.success(offer ? 'Oferta atualizada' : 'Oferta cadastrada');
        onClose();
      },
      onError: (e) => {
        const p = problemOf(e);
        if (p?.code === 'invalid-price') setError('originalPrice', { message: p.detail });
        else if (p?.code === 'invalid-url') setError('productUrl', { message: p.detail });
        else if (p?.errors) Object.entries(p.errors).forEach(([f, m]) => setError(f as FieldPath<OfferForm>, { message: m }));
        else setFormError(errorMessage(e));
      },
    });
  });

  const discount = discountOf(values.originalPrice, values.promoPrice);
  const imageNode = values.imageId ? (
    localImage ? <img src={localImage} alt="Imagem da oferta" style={imageFormatStyle(settings.data?.imageFormat)} />
      : <MediaImage id={values.imageId} alt="Imagem da oferta" style={imageFormatStyle(settings.data?.imageFormat)} />
  ) : undefined;

  return (
    <Drawer open onClose={onClose} title={offer ? 'Editar oferta' : 'Nova oferta'} width="min(1080px, 100vw)"
      destroyOnHidden
      extra={<Space>
        <Button onClick={onClose}>Cancelar</Button>
        <Button type="primary" loading={save.isPending} disabled={uploading} onClick={() => void submit()}>
          {offer ? 'Salvar' : 'Cadastrar oferta'}
        </Button>
      </Space>}>
      <Row gutter={32}>
        <Col xs={24} lg={14}>
          {formError && <Alert type="error" showIcon message={formError} style={{ marginBottom: 16 }} />}
          {imported && <ImportNotice imported={imported} />}
          <Form layout="vertical" component="div">
            <Field control={control} name="productUrl" label="Link do produto" required>
              {(f) => <Input {...f} prefix={<LinkOutlined />} placeholder="https://www.loja.com.br/produto/..." autoFocus={!offer}
                onChange={(e) => { f.onChange(e.target.value); onUrlChange(e.target.value); }} />}
            </Field>
            <Field control={control} name="title" label="Título" required>
              {(f) => <Input {...f} placeholder="Ex.: Fone de Ouvido Bluetooth JBL" maxLength={160} showCount />}
            </Field>
            <Row gutter={16}>
              <Col xs={24} sm={12}>
                <Field control={control} name="promoPrice" label="Preço" required extra="O valor que o cliente paga.">
                  {(f) => <MoneyInput value={f.value as number | undefined} onChange={f.onChange} onBlur={f.onBlur} />}
                </Field>
              </Col>
              <Col xs={24} sm={12}>
                <Field control={control} name="originalPrice" label="Preço antes do desconto"
                  extra={discount
                    ? <Tag color="blue" style={{ marginTop: 4 }}>{discount}% de desconto</Tag>
                    : 'Opcional. Preencha só se estiver em promoção: aparece riscado na mensagem.'}>
                  {(f) => <MoneyInput value={f.value as number | undefined} onChange={f.onChange} onBlur={f.onBlur} />}
                </Field>
              </Col>
            </Row>
            <Row gutter={16}>
              <Col xs={24} sm={12}>
                <Field control={control} name="marketplace" label="Loja" extra="Preenchida pelo link; você pode alterar.">
                  {(f) => <Select {...f} options={MARKETPLACES.map((m) => ({ value: m.value, label: m.label }))} />}
                </Field>
              </Col>
              <Col xs={24} sm={12}>
                <Field control={control} name="category" label="Categoria">
                  {(f) => <AutoComplete {...f} placeholder="Ex.: Eletrônicos"
                    options={(categories.data ?? []).map((c) => ({ value: c }))}
                    filterOption={(input, option) => (option?.value ?? '').toLowerCase().includes(input.toLowerCase())} />}
                </Field>
              </Col>
            </Row>
            <Field control={control} name="coupon" label="Cupom">
              {(f) => <Input {...f} placeholder="Opcional" maxLength={60} />}
            </Field>
            <Field control={control} name="description" label="Descrição">
              {(f) => <Input.TextArea {...f} rows={3} maxLength={2000} showCount placeholder="Opcional. Disponível no modelo como {descricao}." />}
            </Field>
            <Form.Item label="Imagem" extra="JPG, PNG ou WEBP de até 5 MB. Imagens WEBP ou muito grandes são convertidas automaticamente.">
              <Flex gap={12} align="center">
                {imageNode && <div style={{ width: 72, height: 72, borderRadius: 8, overflow: 'hidden', border: '1px solid #E5E7EB' }}>
                  {localImage ? <img src={localImage} alt="" style={{ width: 72, height: 72, objectFit: 'cover' }} />
                    : <MediaImage id={values.imageId!} alt="" style={{ width: 72, height: 72 }} />}
                </div>}
                <Upload accept="image/*" showUploadList={false} beforeUpload={(file) => { void upload(file); return false; }}>
                  <Button icon={<UploadOutlined />} loading={uploading}>{values.imageId ? 'Trocar imagem' : 'Enviar imagem'}</Button>
                </Upload>
                {values.imageId && <Button type="text" danger icon={<DeleteOutlined />} aria-label="Remover imagem"
                  onClick={() => { setValue('imageId', undefined, { shouldDirty: true }); setLocalImage(undefined); }} />}
              </Flex>
            </Form.Item>
            <Field control={control} name="active" label="Situação">
              {(f) => <Space><Switch checked={f.value as boolean} onChange={f.onChange} />
                <Typography.Text>{f.value ? 'Ativa: pode ser usada em campanhas' : 'Inativa'}</Typography.Text></Space>}
            </Field>
          </Form>
        </Col>
        <Col xs={24} lg={10}>
          <div style={{ position: 'sticky', top: 0 }}>
            <Flex justify="space-between" align="center" style={{ marginBottom: 8 }} gap={8}>
              <Typography.Text strong>Prévia da mensagem</Typography.Text>
              <Select size="small" style={{ minWidth: 160 }} value={effectiveTemplate} onChange={setTemplateId}
                loading={templates.isPending} aria-label="Modelo de mensagem"
                options={(templates.data ?? []).map((t) => ({ value: t.id, label: t.isDefault ? `${t.name} (padrão)` : t.name }))} />
            </Flex>
            <MessagePreview preview={preview.data} loading={preview.isFetching} image={imageNode}
              error={preview.isError ? errorMessage(preview.error) : undefined} />
          </div>
        </Col>
      </Row>
    </Drawer>
  );
}

function ImportNotice({ imported }: { imported: ImportedOffer }) {
  const notes = [
    imported.alreadyRegistered && 'Você já tem uma oferta deste produto.',
    imported.promoPrice == null && 'A loja não informou o preço: preencha antes de salvar.',
    imported.priceNote && `${imported.priceNote}: confira antes de publicar.`,
    !imported.imageId && 'Não foi possível trazer a foto: envie uma imagem.',
  ].filter(Boolean);
  if (notes.length === 0) return null;
  return <Alert type="warning" showIcon style={{ marginBottom: 16 }} message={notes.map((n) => <div key={String(n)}>{n}</div>)} />;
}

interface FieldRenderProps {
  value: unknown;
  onChange: (v: unknown) => void;
  onBlur: () => void;
  name: string;
}

function Field({ control, name, label, required, extra, children }: {
  control: Control<OfferForm>; name: FieldPath<OfferForm>; label: string; required?: boolean; extra?: ReactNode;
  children: (field: FieldRenderProps & { value: never }) => ReactNode;
}) {
  return (
    <Controller control={control} name={name} render={({ field, fieldState }) => (
      <Form.Item label={label} required={required} validateStatus={fieldState.error ? 'error' : undefined}
        help={fieldState.error?.message} extra={extra}>
        {children({ value: field.value as never, onChange: field.onChange, onBlur: field.onBlur, name: field.name })}
      </Form.Item>
    )} />
  );
}

function MoneyInput({ value, onChange, onBlur }: { value?: number; onChange: (v: number | undefined) => void; onBlur: () => void }) {
  return (
    <InputNumber<number> style={{ width: '100%' }} prefix="R$" min={0} precision={2} decimalSeparator="," placeholder="0,00"
      value={value ?? null} onChange={(v) => onChange(v ?? undefined)} onBlur={onBlur} />
  );
}
