import { useState } from 'react';
import { Card, Col, Flex, Modal, Progress, Row, Typography } from 'antd';
import {
  CheckCircleFilled, ExclamationCircleFilled, RiseOutlined, SendOutlined, TeamOutlined, WarningFilled, WhatsAppOutlined,
} from '@ant-design/icons';
import { brand } from '@/app/theme';
import { StatTile } from '@/shared/components/StatTile';
import { groupsFor, useCapacity, type Capacity } from '../api/capacityApi';

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;
const AMBER = '#D97706';

const STATUS = {
  ok: { icon: <CheckCircleFilled />, color: brand.success },
  warning: { icon: <ExclamationCircleFilled />, color: AMBER },
  error: { icon: <WarningFilled />, color: '#DC2626' },
};

function advice(c: Capacity): { status: keyof typeof STATUS; title: string; text: string } {
  const idle = c.numbers.filter((n) => !n.ready && n.status !== 'RESTRICTED').length;
  const missing = c.recommended - c.ready;
  const how = idle >= missing
    ? 'Não precisa comprar: aproveite os números parados abaixo.'
    : idle > 0
      ? `Aproveite ${plural(idle, 'número parado', 'números parados')} abaixo e compre mais ${missing - idle}.`
      : `Adicione mais ${plural(missing, 'número', 'números')}.`;
  switch (c.level) {
    case 'NO_NUMBERS':
      return { status: 'warning', title: 'Nenhum número pronto para publicar',
        text: 'O número precisa estar conectado, nos grupos e em uma campanha ativa.' };
    case 'SHORT':
      return { status: 'error', title: 'Faltam números para o seu movimento', text: how };
    case 'NO_RESERVE':
      return { status: 'warning', title: 'Você está sem número reserva', text: `Se um cair, parte dos envios para. ${how}` };
    case 'OK':
      return { status: 'ok', title: 'Você não precisa de outro número agora', text: 'Seus números dão conta dos envios e ainda sobra reserva.' };
  }
}

export function CapacityCard() {
  const c = useCapacity().data;
  const [showGroups, setShowGroups] = useState(false);
  if (!c) return null; // complemento da tela: sem dados, os números continuam utilizáveis

  const a = advice(c);
  const status = STATUS[a.status];
  const risky = c.groupsWithoutNumber + c.groupsWithoutReserve;
  const sentToday = c.numbers.reduce((sum, n) => sum + n.sentToday, 0);

  return (
    <Card style={{ marginBottom: 16 }} styles={{ body: { padding: 24 } }}>
      <Flex align="center" gap={14} style={{ marginBottom: 20 }}>
        <span style={{ color: status.color, fontSize: 28, lineHeight: 1 }}>{status.icon}</span>
        <div>
          <Typography.Title level={5} style={{ margin: 0 }}>{a.title}</Typography.Title>
          <Typography.Text type="secondary">{a.text}</Typography.Text>
          {risky > 0 && c.level !== 'NO_NUMBERS' && (
            <div>
              <Typography.Text type="secondary">{plural(risky, 'grupo está', 'grupos estão')} sem número reserva. </Typography.Text>
              <Typography.Link onClick={() => setShowGroups(true)}>Ver grupos</Typography.Link>
            </div>
          )}
        </div>
      </Flex>

      <Row gutter={[12, 12]}>
        <Col xs={12} lg={6}><StatTile icon={<WhatsAppOutlined />} label="Números prontos" value={c.ready} note={`recomendado: ${c.recommended}`} /></Col>
        <Col xs={12} lg={6}><StatTile icon={<TeamOutlined />} label="Grupos ativos" value={c.activeGroups}
          note={c.groupsFit != null && c.ready > 1 ? `seus números atendem até ${c.groupsFit}` : 'recebendo ofertas'} /></Col>
        <Col xs={12} lg={6}><StatTile icon={<SendOutlined />} label="Enviadas hoje" value={sentToday} note="somando todos os números" /></Col>
        <Col xs={12} lg={6}><StatTile icon={<RiseOutlined />} label="Dia mais cheio" value={c.peakPerDay} note="envios, nos últimos 7 dias" /></Col>
      </Row>

      <Row gutter={[40, 24]} style={{ marginTop: 24 }}>
        <Col xs={24} lg={12}>
          <Typography.Text strong style={{ display: 'block', marginBottom: 12 }}>Uso de hoje por número</Typography.Text>
          <Flex vertical gap={14}>
            {c.numbers.map((n) => (
              <div key={n.id}>
                <Flex justify="space-between" gap={8}>
                  <Typography.Text ellipsis>{n.name}</Typography.Text>
                  <Typography.Text type="secondary" style={{ whiteSpace: 'nowrap' }}>
                    <Typography.Text strong>{n.sentToday}</Typography.Text> de {c.maxPerDay}
                  </Typography.Text>
                </Flex>
                <Progress percent={Math.min(100, (n.sentToday / c.maxPerDay) * 100)} showInfo={false} size={{ height: 8 }}
                  strokeColor={n.sentToday >= c.maxPerDay * 0.8 ? AMBER : brand.primary} aria-label={`Envios de hoje de ${n.name}`} />
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {n.sentThisHour} de {c.maxPerHour} nesta hora
                </Typography.Text>
              </div>
            ))}
          </Flex>
        </Col>
        <Col xs={24} lg={12}>
          <GrowthSteps capacity={c} />
        </Col>
      </Row>

      <Modal open={showGroups} title="Grupos sem número reserva" footer={null} onCancel={() => setShowGroups(false)}>
        <Typography.Paragraph type="secondary">
          Coloque um segundo número nestes grupos e nas campanhas. Se um desconectar, o outro assume.
        </Typography.Paragraph>
        <div style={{ maxHeight: 400, overflow: 'auto' }}>
          {c.groupsAtRisk.map((g) => (
            <Flex key={g.id} justify="space-between" gap={12} style={{ padding: '10px 0', borderTop: `1px solid ${brand.border}` }}>
              <Typography.Text>{g.name}</Typography.Text>
              <Typography.Text type="secondary">{g.onlyNumber ? `só ${g.onlyNumber}` : 'nenhum número'}</Typography.Text>
            </Flex>
          ))}
        </div>
        {risky > c.groupsAtRisk.length && (
          <Typography.Text type="secondary">Mostrando {c.groupsAtRisk.length} de {risky}.</Typography.Text>
        )}
      </Modal>
    </Card>
  );
}

/** Até quantos grupos cada quantidade de números atende no ritmo atual: mostra quando comprar o próximo. */
function GrowthSteps({ capacity: c }: { capacity: Capacity }) {
  const first = Math.max(2, c.ready);
  return (
    <>
      <Typography.Text strong style={{ display: 'block' }}>Quando adicionar outro número</Typography.Text>
      {c.offersPerGroup <= 0 ? (
        <Typography.Text type="secondary">Aparece aqui depois dos primeiros envios.</Typography.Text>
      ) : (
        <>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12, marginBottom: 10 }}>
            No seu ritmo, cerca de {Math.round(c.offersPerGroup)} ofertas por dia em cada grupo, já com 1 número de reserva.
          </Typography.Text>
          {[first, first + 1, first + 2].map((n) => {
            const current = n === c.ready;
            return (
              <Flex key={n} justify="space-between" align="center" gap={12} style={{
                padding: '9px 12px', borderRadius: 8, marginBottom: 4,
                background: current ? '#EFF6FF' : undefined, border: `1px solid ${current ? '#BFDBFE' : 'transparent'}`,
              }}>
                <Typography.Text strong={current}>{n} números{current && ' (você está aqui)'}</Typography.Text>
                <Typography.Text strong={current}>até {plural(groupsFor(n, c.offersPerGroup, c.maxPerDay), 'grupo', 'grupos')}</Typography.Text>
              </Flex>
            );
          })}
        </>
      )}
    </>
  );
}
