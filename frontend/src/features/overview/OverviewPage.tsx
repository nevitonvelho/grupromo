import { Suspense, lazy, type ReactNode } from 'react';
import { Button, Card, Col, Empty, Flex, Progress, Row, Skeleton, Tag, Typography } from 'antd';
import {
  ArrowRightOutlined, CheckCircleFilled, ExclamationCircleFilled, NotificationOutlined, SendOutlined, ShoppingOutlined,
  TeamOutlined, WarningFilled, WhatsAppOutlined,
} from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import dayjs from 'dayjs';
import { Link, useNavigate } from 'react-router-dom';
import { brand } from '@/app/theme';
import { PageHeader } from '@/shared/components/PageHeader';
import { StatTile } from '@/shared/components/StatTile';
import { useAuthStore } from '@/features/auth/authStore';
import { campaignKeys, campaignsApi, upcomingRuns, useCampaigns, type CampaignSummary } from '@/features/campaigns/api/campaignsApi';
import { nextRunLabel } from '@/features/campaigns/components/statusMeta';
import { useUnavailableCount } from '@/features/offers/api/offersApi';
import { MediaImage } from '@/features/offers/components/MediaImage';
import { toBuckets, usePublicationReport } from '@/features/reports/reportsApi';
import { SystemStatusCard } from '@/features/system/components/SystemStatusCard';
import { useCapacity } from '@/features/whatsapp/api/capacityApi';
import { useInstances } from '@/features/whatsapp/api/whatsappApi';
import { STATUS_META } from '@/features/whatsapp/components/statusMeta';
import { attentionItems, type AttentionItem } from './attention';

// A biblioteca de gráficos só é baixada quando há o que desenhar.
const WeekChart = lazy(() => import('@/features/reports/charts').then((m) => ({
  default: ({ data }: { data: Parameters<typeof m.PeriodChart>[0]['data'] }) => (
    <><m.PeriodChart data={data} height={240} /><div style={{ marginTop: 12 }}><m.Legend /></div></>
  ),
})));

const RECENT = { status: 'SENT', page: 0, size: 5 } as const;

export function OverviewPage() {
  const user = useAuthStore((s) => s.user);
  const firstName = user?.name.split(' ')[0];
  const today = dayjs().format('dddd, D [de] MMMM');
  return (
    <>
      <PageHeader title={firstName ? `Olá, ${firstName}` : 'Visão geral'}
        subtitle={today.charAt(0).toUpperCase() + today.slice(1)} />
      {user?.tenant ? <TenantOverview /> : <SystemStatusCard />}
    </>
  );
}

function TenantOverview() {
  const instances = useInstances();
  const capacity = useCapacity();
  const scheduled = useCampaigns({ view: 'SCHEDULED', page: 0, size: 100 });
  const report = usePublicationReport({
    from: dayjs().subtract(6, 'day').format('YYYY-MM-DD'), to: dayjs().format('YYYY-MM-DD'),
  });
  const recent = useQuery({
    queryKey: campaignKeys.publicationList(RECENT), queryFn: () => campaignsApi.publications(RECENT), refetchInterval: 30_000,
  });

  const unavailable = useUnavailableCount();

  const days = report.data?.days ?? [];
  const today = days.at(-1);
  const yesterday = days.at(-2);
  const campaigns = scheduled.data?.items;
  const active = campaigns?.filter((c) => c.status === 'ACTIVE');
  const paused = (campaigns?.length ?? 0) - (active?.length ?? 0);
  const connected = instances.data?.filter((i) => i.status === 'CONNECTED').length;
  const c = capacity.data;
  const ready = instances.isSuccess && capacity.isSuccess && scheduled.isSuccess && report.isSuccess;
  const attention = attentionItems({ instances: instances.data, capacity: c, campaigns, failedToday: today?.failed ?? 0,
    unavailableOffers: unavailable.data });
  const anySent = days.some((d) => d.sent + d.failed + d.cancelled > 0);

  return (
    <Flex vertical gap={16}>
      <Attention items={attention} ready={ready} hasNumbers={Boolean(instances.data?.length)} />

      <Row gutter={[16, 16]}>
        <Col xs={12} lg={6}><StatTile raised icon={<SendOutlined />} label="Enviadas hoje" value={today?.sent}
          note={yesterday && `ontem: ${yesterday.sent.toLocaleString('pt-BR')}`} /></Col>
        <Col xs={12} lg={6}><StatTile raised icon={<NotificationOutlined />} label="Campanhas ativas" value={active?.length}
          note={campaigns && (paused > 0 ? `${paused} ${paused === 1 ? 'pausada' : 'pausadas'}` : 'nenhuma pausada')} /></Col>
        <Col xs={12} lg={6}><StatTile raised icon={<TeamOutlined />} label="Grupos ativos" value={c?.activeGroups}
          note={c && (c.groupsFit != null && c.ready > 1 ? `seus números atendem até ${c.groupsFit}` : 'liberados para ofertas')} /></Col>
        <Col xs={12} lg={6}><StatTile raised icon={<WhatsAppOutlined />} label="Números conectados" value={connected}
          note={instances.data && `de ${instances.data.length} ${instances.data.length === 1 ? 'cadastrado' : 'cadastrados'}`} /></Col>
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={15}>
          <Section title="Publicações nos últimos 7 dias" to="/relatorios" link="Ver relatórios" loading={report.isPending} failed={report.isError}>
            {anySent
              ? <Suspense fallback={<Skeleton active paragraph={{ rows: 6 }} />}><WeekChart data={toBuckets(days)} /></Suspense>
              : <Empty description="Nenhuma publicação nesta semana." />}
          </Section>
        </Col>
        <Col xs={24} lg={9}>
          <Section title="Próximos envios" to="/agendamentos" link="Ver agenda" loading={scheduled.isPending} failed={scheduled.isError}>
            {active?.length
              ? <Rows>{active.slice(0, 5).map((x) => <NextRun key={x.id} campaign={x} />)}</Rows>
              : <EmptyAction text="Nenhuma campanha ativa no momento." to="/campanhas" action="Ir para Campanhas" />}
          </Section>
        </Col>
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={15}>
          <Section title="Últimas ofertas enviadas" to="/historico" link="Ver histórico" loading={recent.isPending} failed={recent.isError}>
            {recent.data?.items.length ? (
              <Rows>
                {recent.data.items.map((p) => (
                  <Flex key={p.id} align="center" gap={12}>
                    <div style={{ width: 40, height: 40, borderRadius: 6, overflow: 'hidden', flexShrink: 0, background: '#F1F5F9',
                      display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#94A3B8' }}>
                      {p.offerImageId ? <MediaImage id={p.offerImageId} alt="" style={{ width: 40, height: 40 }} /> : <ShoppingOutlined />}
                    </div>
                    <div style={{ minWidth: 0, flex: 1 }}>
                      <Typography.Text ellipsis style={{ display: 'block' }}>{p.offerTitle}</Typography.Text>
                      <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontSize: 12 }}>
                        {p.groupName}{p.instanceName && ` · por ${p.instanceName}`}
                      </Typography.Text>
                    </div>
                    <Typography.Text type="secondary" style={{ whiteSpace: 'nowrap', fontSize: 13 }}>{sentLabel(p.sentAt ?? p.dueAt)}</Typography.Text>
                  </Flex>
                ))}
              </Rows>
            ) : <EmptyAction text="As ofertas enviadas aparecem aqui." to="/ofertas" action="Cadastrar ofertas" />}
          </Section>
        </Col>
        <Col xs={24} lg={9}>
          <Section title="Uso dos números hoje" to="/whatsapp" link="Ver números" loading={capacity.isPending} failed={capacity.isError}>
            {c?.numbers.length ? (
              <Rows>
                {c.numbers.map((n) => (
                  <div key={n.id}>
                    <Flex justify="space-between" align="center" gap={8}>
                      <Typography.Text ellipsis>{n.name}</Typography.Text>
                      {n.status === 'CONNECTED'
                        ? <Typography.Text type="secondary" style={{ whiteSpace: 'nowrap' }}>
                            <Typography.Text strong>{n.sentToday}</Typography.Text> de {c.maxPerDay}
                          </Typography.Text>
                        : <Tag color={STATUS_META[n.status].color} style={{ margin: 0 }}>{STATUS_META[n.status].label}</Tag>}
                    </Flex>
                    <Progress percent={Math.min(100, (n.sentToday / c.maxPerDay) * 100)} showInfo={false} size={{ height: 8 }}
                      strokeColor={n.sentToday >= c.maxPerDay * 0.8 ? '#D97706' : brand.primary} aria-label={`Envios de hoje de ${n.name}`} />
                  </div>
                ))}
              </Rows>
            ) : <EmptyAction text="Nenhum número cadastrado." to="/whatsapp" action="Conectar WhatsApp" />}
          </Section>
        </Col>
      </Row>
    </Flex>
  );
}

function sentLabel(at: string) {
  const d = dayjs(at);
  if (d.isSame(dayjs(), 'day')) return d.format('HH:mm');
  return d.isSame(dayjs().subtract(1, 'day'), 'day') ? `ontem, ${d.format('HH:mm')}` : d.format('DD/MM, HH:mm');
}

function Attention({ items, ready, hasNumbers }: { items: AttentionItem[]; ready: boolean; hasNumbers: boolean }) {
  const navigate = useNavigate();
  if (items.length === 0) {
    // Só afirma que está tudo certo depois de conferir tudo.
    if (!ready || !hasNumbers) return null;
    return (
      <Flex align="center" gap={10} style={{ background: brand.white, border: `1px solid ${brand.border}`, borderRadius: 10, padding: '12px 16px' }}>
        <CheckCircleFilled style={{ color: brand.success, fontSize: 18 }} />
        <Typography.Text><strong>Tudo certo.</strong> Nada precisa da sua atenção agora.</Typography.Text>
      </Flex>
    );
  }
  return (
    <Card title="Precisa da sua atenção" styles={{ body: { padding: '4px 24px' } }}>
      {items.map((i, n) => (
        <Flex key={i.key} align="center" gap={12} style={{ padding: '10px 0', borderTop: n ? `1px solid ${brand.border}` : undefined }}>
          {i.level === 'error'
            ? <WarningFilled style={{ color: '#DC2626', fontSize: 18 }} /> : <ExclamationCircleFilled style={{ color: '#D97706', fontSize: 18 }} />}
          <Typography.Text style={{ flex: 1 }}>{i.text}</Typography.Text>
          <Button size="small" onClick={() => navigate(i.to)}>{i.action}</Button>
        </Flex>
      ))}
    </Card>
  );
}

function NextRun({ campaign: c }: { campaign: CampaignSummary }) {
  const left = c.stats.pending + c.stats.processing;
  const groups = c.targets.filter((t) => t.active).length;
  // A 1ª é a próxima execução já mostrada; as demais são estimadas, pois a espera conta do fim de cada rodada.
  const later = left > 0 ? [] : upcomingRuns(c, new Date(), dayjs().endOf('day').toDate(), 5).slice(1);
  return (
    <div>
      <Flex justify="space-between" align="center" gap={8}>
        <Typography.Text strong ellipsis>{c.name}</Typography.Text>
        {left > 0 && <Tag color="processing" style={{ margin: 0 }}>Enviando</Tag>}
      </Flex>
      <Typography.Text type="secondary" style={{ display: 'block', fontSize: 13 }}>
        {left > 0 ? `${left} ${left === 1 ? 'publicação aguardando' : 'publicações aguardando'}` : nextRunLabel(c.nextRunAt!)}
      </Typography.Text>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {c.offersCount} {c.offersCount === 1 ? 'oferta' : 'ofertas'} · {groups} {groups === 1 ? 'grupo' : 'grupos'}
      </Typography.Text>
      {later.length > 0 && (
        <Flex align="center" gap={6} wrap style={{ marginTop: 8 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>Previstos depois:</Typography.Text>
          {later.map((d) => <Tag key={d.getTime()} style={{ margin: 0 }}>{dayjs(d).format('HH:mm')}</Tag>)}
        </Flex>
      )}
    </div>
  );
}

function Section({ title, to, link, loading, failed, children }: {
  title: string; to: string; link: string; loading: boolean; failed: boolean; children: ReactNode;
}) {
  return (
    <Card title={title} style={{ height: '100%' }} extra={<Link to={to}>{link} <ArrowRightOutlined /></Link>}>
      {loading ? <Skeleton active paragraph={{ rows: 4 }} />
        : failed ? <Typography.Text type="secondary">Não foi possível carregar agora. Tentamos de novo em instantes.</Typography.Text>
        : children}
    </Card>
  );
}

function Rows({ children }: { children: ReactNode }) {
  return <Flex vertical gap={16}>{children}</Flex>;
}

function EmptyAction({ text, to, action }: { text: string; to: string; action: string }) {
  const navigate = useNavigate();
  return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={text}><Button onClick={() => navigate(to)}>{action}</Button></Empty>;
}
