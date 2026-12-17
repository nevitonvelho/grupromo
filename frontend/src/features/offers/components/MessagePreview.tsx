import type { ReactNode } from 'react';
import { Alert, Flex, Spin, Typography } from 'antd';
import type { PreviewResponse } from '../api/offersApi';
import { WhatsAppText } from './WhatsAppText';

interface Props {
  preview?: PreviewResponse;
  loading?: boolean;
  image?: ReactNode;
  error?: string;
}

/** Pré-visualização no estilo de uma mensagem do WhatsApp em um grupo. */
export function MessagePreview({ preview, loading, image, error }: Props) {
  return (
    <Flex vertical gap={8}>
      <div style={{ background: '#EFEAE2', borderRadius: 12, padding: 16, minHeight: 160 }}>
        <div style={{ background: '#FFFFFF', borderRadius: '0 8px 8px 8px', padding: 4, maxWidth: 340,
          boxShadow: '0 1px 0.5px rgba(11,20,26,.13)' }}>
          {image && <div style={{ borderRadius: 6, overflow: 'hidden', marginBottom: 4 }}>{image}</div>}
          <div style={{ padding: '4px 6px 6px', fontSize: 14, lineHeight: '19px', color: '#111B21', whiteSpace: 'pre-wrap',
            overflowWrap: 'anywhere' }}>
            {error ? <Typography.Text type="danger">{error}</Typography.Text>
              : preview ? <WhatsAppText text={preview.text} />
              : <Spin size="small" />}
          </div>
        </div>
      </div>
      <Flex justify="space-between" align="center">
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {loading ? 'Atualizando…' : preview ? `${preview.length} / ${preview.limit} caracteres` : ''}
        </Typography.Text>
        {preview?.hasImage && <Typography.Text type="secondary" style={{ fontSize: 12 }}>Enviada como legenda da imagem</Typography.Text>}
      </Flex>
      {preview?.exceedsLimit && (
        <Alert type="warning" showIcon
          message={preview.hasImage
            ? `O texto passa do limite de ${preview.limit} caracteres para legendas de imagem do WhatsApp. Encurte o texto ou a descrição.`
            : `O texto passa do limite de ${preview.limit} caracteres do WhatsApp.`} />
      )}
      {preview && preview.unknownVariables.length > 0 && (
        <Alert type="error" showIcon
          message={`Variável desconhecida: ${preview.unknownVariables.map((v) => `{${v}}`).join(', ')}`} />
      )}
    </Flex>
  );
}
