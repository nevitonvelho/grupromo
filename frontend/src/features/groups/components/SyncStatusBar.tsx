import { Alert, Button, Card, Flex, Spin, Typography } from 'antd';
import { CheckCircleFilled, ExclamationCircleFilled, ReloadOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { formatPhone } from '@/features/whatsapp/api/whatsappApi';
import type { InstanceSync } from '../api/groupsApi';

dayjs.extend(relativeTime);

interface Props {
  instances: InstanceSync[];
  onSync: (instanceId: string) => void;
  syncingId?: string;
}

/** Uma linha por número conectado: buscando, atualizado ou com falha. */
export function SyncStatusBar({ instances, onSync, syncingId }: Props) {
  const connected = instances.filter((i) => i.instanceStatus === 'CONNECTED');
  const disconnectedWithGroups = instances.filter((i) => i.instanceStatus !== 'CONNECTED' && i.syncedAt);

  return (
    <Flex vertical gap={8} style={{ marginBottom: 16 }}>
      {connected.map((i) => {
        const label = `${i.instanceName}${i.phoneNumber ? ` · ${formatPhone(i.phoneNumber)}` : ''}`;
        if (i.syncStatus === 'NEVER') {
          return (
            <Alert key={i.instanceId} type="info" showIcon
              message={<><strong>{label}</strong>: os grupos deste número ainda não foram buscados.</>}
              action={<Button size="small" type="primary" loading={syncingId === i.instanceId}
                onClick={() => onSync(i.instanceId)}>Buscar grupos</Button>} />
          );
        }
        if (i.syncStatus === 'RUNNING') {
          return (
            <Alert key={i.instanceId} type="info" showIcon icon={<Spin size="small" />}
              message={<><strong>{label}</strong>: buscando os grupos no WhatsApp…</>}
              description="Pode levar até um minuto quando o número participa de muitos grupos. A lista aparece aqui sozinha." />
          );
        }
        if (i.syncStatus === 'FAILED') {
          return (
            <Alert key={i.instanceId} type="error" showIcon icon={<ExclamationCircleFilled />}
              message={<><strong>{label}</strong>: {i.syncError ?? 'falha ao buscar os grupos.'}</>}
              action={<Button size="small" loading={syncingId === i.instanceId} onClick={() => onSync(i.instanceId)}>
                Tentar novamente</Button>} />
          );
        }
        return (
          <Card key={i.instanceId} size="small" styles={{ body: { padding: '8px 12px' } }}>
            <Flex justify="space-between" align="center" gap={8} wrap>
              <Typography.Text>
                <CheckCircleFilled style={{ color: '#16A34A', marginRight: 8 }} />
                <strong>{label}</strong>
                <Typography.Text type="secondary"> · grupos atualizados {dayjs(i.syncedAt).fromNow()}</Typography.Text>
              </Typography.Text>
              <Button size="small" type="text" icon={<ReloadOutlined />} loading={syncingId === i.instanceId}
                onClick={() => onSync(i.instanceId)}>
                Atualizar
              </Button>
            </Flex>
          </Card>
        );
      })}
      {disconnectedWithGroups.length > 0 && (
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {disconnectedWithGroups.map((i) => i.instanceName).join(', ')}{' '}
          {disconnectedWithGroups.length > 1 ? 'estão desconectados' : 'está desconectado'}: os grupos desses
          números não são atualizados até a reconexão.
        </Typography.Text>
      )}
    </Flex>
  );
}
