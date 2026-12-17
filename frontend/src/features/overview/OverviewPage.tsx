import { Button, Card, Col, Row, Statistic, Typography } from 'antd';
import { ArrowRightOutlined, WhatsAppOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '@/shared/components/PageHeader';
import { SystemStatusCard } from '@/features/system/components/SystemStatusCard';
import { useAuthStore } from '@/features/auth/authStore';
import { useInstances } from '@/features/whatsapp/api/whatsappApi';

function WhatsAppSummaryCard() {
  const navigate = useNavigate();
  const instances = useInstances();
  const list = instances.data ?? [];
  const connected = list.filter((i) => i.status === 'CONNECTED').length;

  return (
    <Card title={<><WhatsAppOutlined style={{ color: '#16A34A', marginRight: 8 }} />Números de WhatsApp</>}
      loading={instances.isPending}
      extra={<Button type="link" onClick={() => navigate('/whatsapp')}>Gerenciar <ArrowRightOutlined /></Button>}>
      {list.length === 0 ? (
        <>
          <Typography.Paragraph type="secondary">
            Nenhum número conectado ainda. Conecte seu WhatsApp para começar a publicar ofertas.
          </Typography.Paragraph>
          <Button type="primary" onClick={() => navigate('/whatsapp')}>Conectar WhatsApp</Button>
        </>
      ) : (
        <Row gutter={16}>
          <Col span={12}><Statistic title="Conectados" value={connected} /></Col>
          <Col span={12}><Statistic title="Cadastrados" value={list.length} /></Col>
        </Row>
      )}
    </Card>
  );
}

export function OverviewPage() {
  const user = useAuthStore((s) => s.user);
  const firstName = user?.name.split(' ')[0];
  return (
    <>
      <PageHeader title={firstName ? `Olá, ${firstName}` : 'Visão geral'}
        subtitle="Acompanhe a situação da plataforma e da sua conta." />
      <Row gutter={[24, 24]}>
        {user?.tenant && (
          <Col xs={24} lg={12}>
            <WhatsAppSummaryCard />
          </Col>
        )}
        <Col xs={24} lg={12}>
          <SystemStatusCard />
        </Col>
      </Row>
    </>
  );
}
