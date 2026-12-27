import type { ReactNode } from 'react';
import { Button, Card, Flex, Popover, Spin, Typography } from 'antd';
import { CheckCircleFilled, DownOutlined, ExclamationCircleFilled, MinusCircleFilled, ReloadOutlined } from '@ant-design/icons';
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

const ok = <CheckCircleFilled style={{ color: '#16A34A' }} />;
const failed = <ExclamationCircleFilled style={{ color: '#DC2626' }} />;
const off = <MinusCircleFilled style={{ color: '#9CA3AF' }} />;

const isConnected = (i: InstanceSync) => i.instanceStatus === 'CONNECTED';
const numbers = (n: number) => `${n} ${n === 1 ? 'número' : 'números'}`;

/** Do mais urgente ao que está em dia; dentro de cada situação, o atualizado há mais tempo primeiro. */
function rank(i: InstanceSync) {
  if (!isConnected(i)) return 3;
  return i.syncStatus === 'FAILED' ? 0 : i.syncStatus === 'DONE' ? 2 : 1;
}

/** Uma linha só, com qualquer quantidade de números; a situação de cada um abre ao clicar. */
export function SyncStatusBar({ instances, onSync, syncingId }: Props) {
  // Desconectado que nunca buscou grupos não tem nada a mostrar nesta tela.
  const shown = instances.filter((i) => isConnected(i) || i.syncedAt)
    .sort((a, b) => rank(a) - rank(b) || (a.syncedAt ?? '').localeCompare(b.syncedAt ?? ''));
  if (shown.length === 0) return null;
  const connected = shown.filter(isConnected);
  const disconnected = shown.length - connected.length;
  const { icon, text } = summary(connected);

  return (
    <Card size="small" style={{ marginBottom: 16 }} styles={{ body: { padding: '8px 12px 8px 16px' } }}>
      <Flex justify="space-between" align="center" gap={12}>
        <Flex align="center" gap={10} style={{ minWidth: 0 }}>
          {icon}
          <Typography.Text>
            {text}
            {disconnected > 0 && <Typography.Text type="secondary"> · {numbers(disconnected)} {disconnected === 1 ? 'desconectado' : 'desconectados'}</Typography.Text>}
          </Typography.Text>
        </Flex>
        <Popover trigger="click" placement="bottomRight" arrow={false} title="Atualização dos grupos por número"
          content={<div style={{ width: 'min(420px, calc(100vw - 64px))', maxHeight: 360, overflowY: 'auto' }}>
            {shown.map((i) => <NumberRow key={i.instanceId} item={i} loading={syncingId === i.instanceId} onSync={() => onSync(i.instanceId)} />)}
          </div>}>
          <Button size="small" type="text" icon={<DownOutlined />} iconPlacement="end">Ver números</Button>
        </Popover>
      </Flex>
    </Card>
  );
}

function summary(connected: InstanceSync[]): { icon: ReactNode; text: ReactNode } {
  if (connected.length === 0) return { icon: off, text: 'Nenhum número conectado: os grupos não são atualizados' };
  const problems = connected.filter((i) => i.syncStatus === 'FAILED');
  if (problems.length > 0) {
    return { icon: failed, text: problems.length === 1
      ? <>Não foi possível buscar os grupos de <strong>{problems[0]!.instanceName}</strong></>
      : <>Não foi possível buscar os grupos de <strong>{numbers(problems.length)}</strong></> };
  }
  const running = connected.filter((i) => i.syncStatus !== 'DONE');
  if (running.length > 0) {
    return { icon: <Spin size="small" />, text: <><strong>{running.length === 1 ? running[0]!.instanceName : numbers(running.length)}</strong>:
      {' '}buscando os grupos no WhatsApp… Pode levar até um minuto.</> };
  }
  const oldest = connected.map((i) => i.syncedAt).filter((d) => d != null).sort()[0];
  return { icon: ok, text: <>
    <strong>{numbers(connected.length)}</strong> com os grupos em dia
    {oldest && <Typography.Text type="secondary"> · {connected.length > 1 ? 'o mais antigo foi atualizado' : 'atualizado'} {dayjs(oldest).fromNow()}</Typography.Text>}
  </> };
}

function NumberRow({ item: i, loading, onSync }: { item: InstanceSync; loading: boolean; onSync: () => void }) {
  const connected = isConnected(i);
  const busy = i.syncStatus === 'RUNNING';
  const detail = !connected ? 'Desconectado: reconecte para atualizar'
    : busy ? 'Buscando os grupos…'
    : i.syncStatus === 'FAILED' ? i.syncError ?? 'Falha ao buscar os grupos.'
    : i.syncedAt ? `Atualizado ${dayjs(i.syncedAt).fromNow()}` : 'Grupos ainda não buscados';
  return (
    <Flex align="center" gap={10} style={{ padding: '8px 4px' }}>
      {!connected ? off : busy ? <Spin size="small" /> : i.syncStatus === 'FAILED' ? failed : i.syncStatus === 'DONE' ? ok : off}
      <div style={{ flex: 1, minWidth: 0 }}>
        <Typography.Text ellipsis style={{ display: 'block' }}>
          <strong>{i.instanceName}</strong>
          {i.phoneNumber && <Typography.Text type="secondary"> {formatPhone(i.phoneNumber)}</Typography.Text>}
        </Typography.Text>
        <Typography.Text type={connected && i.syncStatus === 'FAILED' ? 'danger' : 'secondary'} style={{ fontSize: 12 }}>{detail}</Typography.Text>
      </div>
      {connected && <Button size="small" type="text" icon={<ReloadOutlined />} loading={loading} disabled={busy}
        aria-label={`Atualizar grupos de ${i.instanceName}`} onClick={onSync} />}
    </Flex>
  );
}
