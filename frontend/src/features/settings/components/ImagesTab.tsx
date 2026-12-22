import { Alert, App, Flex, Radio, Skeleton, Typography } from 'antd';
import { useAuthStore } from '@/features/auth/authStore';
import { errorMessage } from '@/shared/api/http';
import { useTenantSettings, useUpdateTenantSettings, type ImageFormat } from '../api/settingsApi';

const OPTIONS: { value: ImageFormat; label: string; hint: string }[] = [
  { value: 'SQUARE_FIT', label: 'Quadrada com fundo branco (recomendado)', hint: 'Mostra o produto inteiro e completa as sobras com branco.' },
  { value: 'SQUARE_CROP', label: 'Quadrada cortada', hint: 'Preenche o quadrado com o centro da imagem; as bordas são cortadas.' },
  { value: 'ORIGINAL', label: 'Original da loja', hint: 'Envia como veio. O WhatsApp pode cortar imagens muito altas na conversa.' },
];

/** Miniatura de um produto "alto" em cada formato. */
function Sample({ format }: { format: ImageFormat }) {
  const square = format !== 'ORIGINAL';
  return (
    <svg width={64} height={88} viewBox="0 0 64 88" aria-hidden style={{ flexShrink: 0 }}>
      <svg x={0} y={square ? 12 : 0} width={64} height={square ? 64 : 88} viewBox={square ? '0 0 64 64' : '0 0 64 88'}>
        <rect width={64} height={88} fill="#FFFFFF" />
        <g transform={format === 'SQUARE_FIT' ? 'translate(8.7 0) scale(0.727)' : format === 'SQUARE_CROP' ? 'translate(0 -12)' : undefined}>
          <rect width={64} height={88} fill="#2563EB" />
          <rect width={64} height={14} fill="#0F172A" />
          <circle cx={32} cy={44} r={16} fill="#FFFFFF" />
          <rect y={78} width={64} height={10} fill="#0F172A" />
        </g>
      </svg>
      <rect x={0.5} y={square ? 12.5 : 0.5} width={63} height={square ? 63 : 87} fill="none" stroke="#CBD5E1" />
    </svg>
  );
}

export function ImagesTab() {
  const { message } = App.useApp();
  const canEdit = useAuthStore((s) => s.user?.role) === 'TENANT_ADMIN';
  const settings = useTenantSettings();
  const update = useUpdateTenantSettings();

  if (settings.isLoading) return <Skeleton active />;
  if (settings.error) return <Alert type="error" showIcon message={errorMessage(settings.error)} />;

  return (
    <div style={{ maxWidth: 640 }}>
      <Typography.Title level={5} style={{ marginTop: 0 }}>Formato das imagens das ofertas</Typography.Title>
      <Typography.Paragraph type="secondary">
        Vale para os próximos envios, inclusive das ofertas já cadastradas. A imagem guardada na oferta não muda.
      </Typography.Paragraph>
      {!canEdit && (
        <Alert type="info" showIcon message="Só o administrador da empresa altera esta configuração." style={{ marginBottom: 16 }} />
      )}
      <Radio.Group value={update.isPending ? update.variables.imageFormat : settings.data?.imageFormat}
        disabled={!canEdit || update.isPending} aria-label="Formato das imagens"
        onChange={(e) => update.mutate({ imageFormat: e.target.value as ImageFormat }, {
          onSuccess: () => void message.success('Formato das imagens salvo'),
          onError: (err) => void message.error(errorMessage(err)),
        })}>
        <Flex vertical gap={16}>
          {OPTIONS.map((o) => (
            <Radio key={o.value} value={o.value}>
              <Flex align="center" gap={16}>
                <Sample format={o.value} />
                <div>
                  <Typography.Text strong>{o.label}</Typography.Text>
                  <Typography.Text type="secondary" style={{ display: 'block' }}>{o.hint}</Typography.Text>
                </div>
              </Flex>
            </Radio>
          ))}
        </Flex>
      </Radio.Group>
    </div>
  );
}
