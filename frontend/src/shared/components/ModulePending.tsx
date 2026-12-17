import { Card, Empty, Tag, Typography } from 'antd';
import type { NavItem } from '@/shared/config/navigation';

/**
 * Estado exibido para módulos ainda não entregues. Deixa explícito que o recurso
 * não está disponível, sem botões ou dados fictícios.
 */
export function ModulePending({ item }: { item: NavItem }) {
  return (
    <Card>
      <Empty
        image={Empty.PRESENTED_IMAGE_SIMPLE}
        description={
          <>
            <Typography.Title level={5} style={{ marginBottom: 4 }}>
              {item.label} ainda não está disponível
            </Typography.Title>
            <Typography.Paragraph type="secondary" style={{ maxWidth: 420, margin: '0 auto 12px' }}>
              {item.summary}
            </Typography.Paragraph>
            <Tag color="green">Previsto para a Etapa {item.stage}</Tag>
          </>
        }
      />
    </Card>
  );
}
