import { Alert, Button, Card, Dropdown, Flex, Popconfirm, Tag, Typography } from 'antd';
import { DeleteOutlined, DisconnectOutlined, EditOutlined, MoreOutlined, QrcodeOutlined, WhatsAppOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { brand } from '@/app/theme';
import { formatPhone, type WhatsAppInstance } from '../api/whatsappApi';
import { notReadyReason, type NumberUsage } from '../api/capacityApi';
import { STATUS_META } from './statusMeta';

dayjs.extend(relativeTime);

interface InstanceCardProps {
  instance: WhatsAppInstance;
  /** Ausente enquanto carrega. */
  usage?: NumberUsage;
  busy: boolean;
  onConnect: () => void;
  onDisconnect: () => void;
  onRename: () => void;
  onDelete: () => void;
}

export function InstanceCard({ instance, usage, busy, onConnect, onDisconnect, onRename, onDelete }: InstanceCardProps) {
  const meta = STATUS_META[instance.status];
  const connected = instance.status === 'CONNECTED';

  return (
    <Card style={{ height: '100%' }} styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12, height: '100%' } }}>
      <Flex justify="space-between" align="flex-start" gap={8}>
        <Flex gap={12} align="center" style={{ minWidth: 0 }}>
          <Flex align="center" justify="center" style={{
            width: 40, height: 40, borderRadius: 10, flexShrink: 0,
            background: connected ? '#DCFCE7' : '#F1F5F9', color: connected ? brand.success : '#64748B', fontSize: 20,
          }}>
            <WhatsAppOutlined />
          </Flex>
          <div style={{ minWidth: 0 }}>
            <Typography.Text strong ellipsis style={{ display: 'block' }}>{instance.name}</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {formatPhone(instance.phoneNumber) ?? 'Número ainda não conectado'}
            </Typography.Text>
          </div>
        </Flex>
        <Dropdown
          trigger={['click']}
          menu={{
            items: [
              { key: 'rename', icon: <EditOutlined />, label: 'Renomear', onClick: onRename },
              { type: 'divider' },
              { key: 'delete', danger: true, icon: <DeleteOutlined />, label: 'Excluir', onClick: onDelete },
            ],
          }}
        >
          <Button type="text" icon={<MoreOutlined />} aria-label={`Mais ações para ${instance.name}`} />
        </Dropdown>
      </Flex>

      <Flex align="center" gap={8}>
        <Tag color={meta.color}>{meta.label}</Tag>
        {instance.profileName && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{instance.profileName}</Typography.Text>
        )}
      </Flex>

      {instance.statusReason && instance.status !== 'CONNECTED' && (
        <Alert type={instance.status === 'RESTRICTED' ? 'error' : 'warning'} showIcon message={instance.statusReason}
          style={{ fontSize: 13 }} />
      )}

      {connected && usage && (
        <Typography.Text type={usage.ready ? undefined : 'warning'} style={{ fontSize: 13 }}>
          {notReadyReason(usage) ?? `Publica em ${usage.groups} ${usage.groups === 1 ? 'grupo' : 'grupos'}`}
        </Typography.Text>
      )}

      <Typography.Text type="secondary" style={{ fontSize: 12, marginTop: 'auto' }}>
        {connected && instance.connectedAt
          ? `Conectado ${dayjs(instance.connectedAt).fromNow()}`
          : `Adicionado em ${dayjs(instance.createdAt).format('DD/MM/YYYY')}`}
      </Typography.Text>

      <Flex gap={8}>
        {connected ? (
          <Popconfirm title="Desconectar este número?" okText="Desconectar" cancelText="Cancelar"
            description="Você poderá conectar de novo com um novo QR Code." onConfirm={onDisconnect}>
            <Button icon={<DisconnectOutlined />} loading={busy} block>Desconectar</Button>
          </Popconfirm>
        ) : (
          <Button type="primary" icon={<QrcodeOutlined />} onClick={onConnect} loading={busy} block>
            {instance.status === 'PENDING' ? 'Conectar' : 'Reconectar'}
          </Button>
        )}
      </Flex>
    </Card>
  );
}
