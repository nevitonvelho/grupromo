import { Flex, Popover, Tag, Tooltip } from 'antd';
import { formatPhone } from '@/features/whatsapp/api/whatsappApi';
import type { GroupSender } from '../api/groupsApi';

const VISIBLE = 2;

/** Os números da empresa no grupo: os que podem publicar primeiro, e o excedente em "+N". */
export function SenderTags({ senders }: { senders: GroupSender[] }) {
  const sorted = [...senders].sort((a, b) => Number(b.canSend) - Number(a.canSend) || a.priority - b.priority);
  // Um "+1" ocuparia o mesmo espaço do próprio número.
  const visible = sorted.length <= VISIBLE + 1 ? sorted : sorted.slice(0, VISIBLE);
  const hidden = sorted.slice(visible.length);
  return (
    <Flex gap={4} wrap>
      {visible.map((s) => <SenderTag key={s.instanceId} sender={s} />)}
      {hidden.length > 0 && (
        <Popover trigger={['hover', 'click']} title={`${sorted.length} números neste grupo`}
          content={<Flex gap={4} wrap style={{ maxWidth: 320, maxHeight: 240, overflowY: 'auto' }}>
            {sorted.map((s) => <SenderTag key={s.instanceId} sender={s} />)}
          </Flex>}>
          <Tag tabIndex={0} role="button" style={{ marginInlineEnd: 0, cursor: 'pointer' }}>+{hidden.length}</Tag>
        </Popover>
      )}
    </Flex>
  );
}

function SenderTag({ sender: s }: { sender: GroupSender }) {
  return (
    <Tooltip title={
      s.status === 'REMOVED' ? 'Este número não participa mais do grupo.'
        : [formatPhone(s.phoneNumber), s.role !== 'MEMBER' ? 'administrador do grupo' : 'participante',
          s.instanceStatus !== 'CONNECTED' ? 'número desconectado' : undefined].filter(Boolean).join(' · ')
    }>
      <Tag color={s.status === 'REMOVED' ? undefined : s.canSend ? 'green' : 'orange'}
        style={{ textDecoration: s.status === 'REMOVED' ? 'line-through' : undefined, marginInlineEnd: 0 }}>
        {s.instanceName ?? 'Número'}{s.role !== 'MEMBER' && s.status === 'ACTIVE' ? ' · admin' : ''}
      </Tag>
    </Tooltip>
  );
}
