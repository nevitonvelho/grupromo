import { Flex, Tag, Tooltip, Typography } from 'antd';
import { WhatsAppOutlined } from '@ant-design/icons';
import type { CampaignTarget } from '../api/campaignsApi';

/** Grupos em que a campanha publica, pelo nome, com participantes e link de origem. */
export function CampaignTargets({ targets }: { targets: CampaignTarget[] }) {
  if (targets.length === 0) return <Typography.Text type="secondary">Nenhum grupo</Typography.Text>;
  return (
    <Flex vertical gap={6} style={{ maxHeight: 180, overflowY: 'auto' }}>
      {targets.map((t) => (
        <Flex key={t.id} gap={8} align="center" wrap>
          <WhatsAppOutlined style={{ color: '#2563EB' }} />
          <Typography.Text strong>{t.name}</Typography.Text>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {[t.participantsCount != null && `${t.participantsCount} participante(s)`,
              t.links.length > 0 && `pelo link ${t.links.map((l) => `“${l}”`).join(', ')}`].filter(Boolean).join(' · ')}
          </Typography.Text>
          {!t.active && <Tag color="warning">Desativado: não recebe</Tag>}
        </Flex>
      ))}
    </Flex>
  );
}

/** Versão de uma linha, para as listas: os primeiros nomes e "+N" com os demais. */
export function TargetNames({ targets, max = 3 }: { targets: CampaignTarget[]; max?: number }) {
  const active = targets.filter((t) => t.active);
  if (active.length === 0) return <Typography.Text type="warning" style={{ fontSize: 12 }}>Nenhum grupo ativo</Typography.Text>;
  const rest = active.slice(max);
  return (
    <Flex gap={4} wrap style={{ marginTop: 4 }}>
      {active.slice(0, max).map((t) => (
        <Tag key={t.id} icon={<WhatsAppOutlined />} color="blue" style={{ marginInlineEnd: 0 }}>{t.name}</Tag>
      ))}
      {rest.length > 0 && <Tooltip title={rest.map((t) => t.name).join(', ')}><Tag>+{rest.length}</Tag></Tooltip>}
    </Flex>
  );
}
