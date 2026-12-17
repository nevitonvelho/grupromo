import { Alert, Button, Card, Flex, List, Skeleton, Tag, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { errorMessage } from '@/shared/api/http';
import { useSystemStatus, type ComponentStatus, type OverallStatus } from '../api/systemApi';

const COMPONENT_LABELS: Record<string, { label: string; description: string }> = {
  database: { label: 'Banco de dados', description: 'Armazenamento de contas, ofertas e campanhas' },
  redis: { label: 'Fila de processamento', description: 'Agendamentos e envio das publicações' },
  evolution: { label: 'Conexão WhatsApp', description: 'Serviço que conecta seus números' },
};

const COMPONENT_TAG: Record<ComponentStatus, { color: string; text: string }> = {
  UP: { color: 'success', text: 'Operacional' },
  DOWN: { color: 'error', text: 'Indisponível' },
  UNKNOWN: { color: 'default', text: 'Desconhecido' },
};

const OVERALL: Record<OverallStatus, { type: 'success' | 'warning' | 'error'; message: string }> = {
  UP: { type: 'success', message: 'Todos os serviços estão operacionais.' },
  DEGRADED: {
    type: 'warning',
    message: 'A conexão com o WhatsApp está indisponível. O painel funciona, mas envios ficam pausados.',
  },
  DOWN: { type: 'error', message: 'Serviços essenciais estão indisponíveis.' },
};

export function SystemStatusCard() {
  const { data, isPending, isError, error, refetch, isFetching } = useSystemStatus();

  return (
    <Card
      title="Situação da plataforma"
      extra={
        <Button
          type="text"
          icon={<ReloadOutlined />}
          loading={isFetching}
          onClick={() => refetch()}
          aria-label="Atualizar situação"
        />
      }
    >
      {isPending && <Skeleton active paragraph={{ rows: 3 }} />}

      {isError && (
        <Alert
          type="error"
          showIcon
          message="Não foi possível consultar a situação da plataforma"
          description={errorMessage(error)}
        />
      )}

      {data && (
        <Flex vertical gap={16}>
          <Alert type={OVERALL[data.status].type} showIcon message={OVERALL[data.status].message} />
          <List
            dataSource={Object.entries(data.components)}
            renderItem={([key, status]) => {
              const meta = COMPONENT_LABELS[key] ?? { label: key, description: '' };
              const tag = COMPONENT_TAG[status];
              return (
                <List.Item extra={<Tag color={tag.color}>{tag.text}</Tag>}>
                  <List.Item.Meta title={meta.label} description={meta.description} />
                </List.Item>
              );
            }}
          />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            Versão {data.version} · verificado às {dayjs(data.checkedAt).format('HH:mm:ss')}
          </Typography.Text>
        </Flex>
      )}
    </Card>
  );
}
