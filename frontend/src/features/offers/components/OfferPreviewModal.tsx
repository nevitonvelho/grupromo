import { useState } from 'react';
import { App, Button, Flex, Modal, Select, Typography } from 'antd';
import { CopyOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import { IMAGE_FORMAT, imageFormatStyle, useTenantSettings } from '@/features/settings/api/settingsApi';
import { errorMessage } from '@/shared/api/http';
import { usePreview, useTemplates, type Offer } from '../api/offersApi';
import { MediaImage } from './MediaImage';
import { MessagePreview } from './MessagePreview';

/** Prévia de uma oferta salva com qualquer modelo; permite copiar o texto. */
export function OfferPreviewModal({ offer, onClose }: { offer: Offer | null; onClose: () => void }) {
  const { message } = App.useApp();
  const templates = useTemplates();
  const settings = useTenantSettings();
  const [templateId, setTemplateId] = useState<string>();
  const effective = templateId ?? templates.data?.find((t) => t.isDefault)?.id;
  const preview = usePreview(offer && effective ? { offerId: offer.id, templateId: effective } : null);

  const copy = async () => {
    if (!preview.data) return;
    await navigator.clipboard.writeText(preview.data.text);
    message.success('Texto copiado');
  };

  return (
    <Modal open={offer !== null} onCancel={onClose} title="Prévia da mensagem" width={440} destroyOnHidden
      footer={<Button icon={<CopyOutlined />} disabled={!preview.data} onClick={() => void copy()}>Copiar texto</Button>}>
      {offer && (
        <Flex vertical gap={12}>
          <Flex align="center" gap={8}>
            <Typography.Text type="secondary">Modelo:</Typography.Text>
            <Select size="small" style={{ flex: 1 }} value={effective} onChange={setTemplateId} aria-label="Modelo de mensagem"
              options={(templates.data ?? []).map((t) => ({ value: t.id, label: t.isDefault ? `${t.name} (padrão)` : t.name }))} />
          </Flex>
          {offer.imageId && settings.data && (
            <Typography.Text type="secondary">
              Imagem: {IMAGE_FORMAT[settings.data.imageFormat]} · <Link to="/configuracoes?aba=imagens">Trocar formato</Link>
            </Typography.Text>
          )}
          <MessagePreview preview={preview.data} loading={preview.isFetching}
            error={preview.isError ? errorMessage(preview.error) : undefined}
            image={offer.imageId ? <MediaImage id={offer.imageId} alt={offer.title} style={imageFormatStyle(settings.data?.imageFormat)} /> : undefined} />
        </Flex>
      )}
    </Modal>
  );
}
