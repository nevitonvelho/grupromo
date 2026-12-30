import { useState } from 'react';
import { Alert, Descriptions, Drawer, Flex, Result, Skeleton, Space, Statistic, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { errorMessage } from '@/shared/api/http';
import { WhatsAppText } from '@/features/offers/components/WhatsAppText';
import { PRICE_STALE_HOURS, priceFreshness } from '@/features/offers/api/offersApi';
import { formatPhone } from '@/features/whatsapp/api/whatsappApi';
import { useCampaign, usePublications, type CampaignDetail } from '../api/campaignsApi';
import { CampaignActions } from './CampaignActions';
import { CampaignTargets } from './CampaignTargets';
import { PublicationsTable } from './PublicationsTable';
import { CAMPAIGN_STATUS, SCHEDULE_TYPE, nextRunLabel, scheduleSummary } from './statusMeta';

export function CampaignDetailDrawer({ id, onClose, onEdit }: {
  id: string; onClose: () => void; onEdit: (c: CampaignDetail) => void;
}) {
  const campaign = useCampaign(id);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const publications = usePublications({ campaignId: id, page, size });
  const c = campaign.data;
  const s = c?.summary;

  return (
    <Drawer open onClose={onClose} width="min(1080px, 100vw)" destroyOnHidden
      title={s ? <Space>{s.name}<Tag color={CAMPAIGN_STATUS[s.status].color}>{CAMPAIGN_STATUS[s.status].label}</Tag></Space> : 'Campanha'}
      extra={s && c && <CampaignActions campaign={s} onEdit={() => onEdit(c)} onDeleted={onClose} />}>
      {campaign.isError && <Result status="error" title="Não foi possível carregar a campanha" subTitle={errorMessage(campaign.error)} />}
      {campaign.isLoading && <Skeleton active />}
      {c && s && (
        <Flex vertical gap={20}>
          <StalePrices detail={c} />
          {s.status === 'DRAFT' && <Alert type="info" showIcon message="Rascunho: nada é publicado ainda"
            description={s.offersCount === 0 ? 'Inclua ao menos uma oferta para poder publicar.' : 'Clique em Continuar para revisar e publicar.'} />}
          {s.pauseReason && <Alert type="warning" showIcon message="Campanha pausada automaticamente" description={s.pauseReason} />}
          <Flex gap={32} wrap>
            <Statistic title="Enviadas" value={s.stats.sent} />
            <Statistic title="Aguardando" value={s.stats.pending + s.stats.processing} />
            <Statistic title="Falharam" value={s.stats.failed} valueStyle={s.stats.failed ? { color: '#DC2626' } : undefined} />
            <Statistic title="Canceladas" value={s.stats.cancelled} />
            <Statistic title="Execuções" value={s.runCount} />
          </Flex>
          <Descriptions bordered size="small" column={{ xs: 1, md: 2 }} items={[
            { key: 'type', label: 'Agendamento', children: `${SCHEDULE_TYPE[s.scheduleType]} · ${scheduleSummary(s)}` },
            { key: 'next', label: 'Próxima execução', children: s.scheduleType === 'CLONE' ? 'Quando sair uma oferta nos grupos' : s.nextRunAt
              ? (s.status === 'PAUSED' ? 'Pausada: não publica até ser retomada' : nextRunLabel(s.nextRunAt)) : '—' },
            { key: 'window', label: 'Janela', children: s.windowStart ? `${s.windowStart.slice(0, 5)} às ${s.windowEnd?.slice(0, 5)}` : 'Qualquer horário' },
            { key: 'interval', label: 'Intervalo', children: `${s.intervalSeconds} s entre mensagens de um número` },
            s.scheduleType === 'CLONE'
              ? { key: 'sources', label: 'Grupos acompanhados', span: 2, children: c.sources?.map((g) => g.name).join(', ') || '—' }
              : { key: 'offers', label: 'Ofertas', span: 2, children: <OfferQueue detail={c} /> },
            { key: 'groups', label: `Publica em (${s.targets.filter((t) => t.active).length} grupo(s))`, span: 2, children: (
              <>
                <CampaignTargets targets={s.targets} />
                {c.links.length > 0 && <Typography.Text type="secondary" style={{ display: 'block', marginTop: 6, fontSize: 12 }}>
                  Grupos novos dos links {c.links.map((l) => `“${l.name}”`).join(', ')} entram automaticamente.</Typography.Text>}
              </>
            ) },
            { key: 'numbers', label: 'Números', span: 2,
              children: c.instances.map((i) => `${i.name}${i.phoneNumber ? ` (${formatPhone(i.phoneNumber)})` : ''}`).join(', ') },
          ]} />
          <div>
            <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>Texto da campanha</Typography.Text>
            <div style={{ background: '#F8FAFC', border: '1px solid #E2E8F0', borderRadius: 8, padding: 12, whiteSpace: 'pre-wrap' }}>
              <WhatsAppText text={c.messageBody} />
            </div>
          </div>
          <div>
            <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>Publicações</Typography.Text>
            <PublicationsTable data={publications.data} loading={publications.isFetching} page={page} size={size}
              onPage={(p, sz) => { setPage(p); setSize(sz); }}
              emptyText={s.nextRunAt ? `A primeira execução está prevista para ${dayjs(s.nextRunAt).format('DD/MM/YYYY HH:mm')}.`
                : s.scheduleType === 'CLONE' ? 'Nenhuma oferta clonada ainda.' : undefined} />
          </div>
        </Flex>
      )}
    </Drawer>
  );
}

/** Primeiro as próximas, numeradas na ordem de envio; depois as demais da fila e as já publicadas. */
function OfferQueue({ detail }: { detail: CampaignDetail }) {
  const { offers, summary } = detail;
  if (offers.length === 0) return <>—</>;
  const rounds = summary.scheduleType === 'RECURRING';
  const position = new Map(detail.upcomingOfferIds.map((id, i) => [id, i + 1]));
  const rank = (o: (typeof offers)[number]) => position.get(o.id) ?? (!o.lastSentAt ? 1e6 : 2e6);
  const sorted = [...offers].sort((a, b) => rank(a) - rank(b) || (a.lastSentAt ?? '').localeCompare(b.lastSentAt ?? ''));
  const waiting = offers.filter((o) => o.active && !o.lastSentAt).length;
  return (
    <>
      <Typography.Text type="secondary" style={{ display: 'block', marginBottom: 6 }}>
        {offers.length} oferta(s) · {waiting} ainda não publicada(s)
        {rounds && ` · até ${summary.offersPerRun} por rodada`}{summary.mixOffers && ' · saem sortidas'}{rounds && summary.pinnedCount > 0 && ` · ${summary.pinnedCount} fixada(s) em rodízio, até ${summary.pinnedPerRun} `
          + (summary.pinnedEveryRuns > 1 ? `a cada ${summary.pinnedEveryRuns} rodadas` : 'por rodada')}
      </Typography.Text>
      {position.size > 0 && <Typography.Text strong style={{ display: 'block', marginBottom: 2, fontSize: 12 }}>
        Próximos envios, nesta ordem</Typography.Text>}
      <div style={{ maxHeight: 240, overflowY: 'auto' }}>
        {sorted.map((o) => (
          <Flex key={o.id} justify="space-between" gap={12} style={{ padding: '3px 0' }}>
            <Typography.Text ellipsis={{ tooltip: o.name }} type={position.has(o.id) ? undefined : 'secondary'}>
              {position.has(o.id) && `${position.get(o.id)}. `}{o.name}</Typography.Text>
            <Space size={4} style={{ flexShrink: 0 }}>
              {o.pinned && <Tag color="blue" style={{ marginInlineEnd: 0 }}>Fixada</Tag>}
              {o.unavailableReason ? <Tag color="error" title={o.unavailableReason} style={{ marginInlineEnd: 0 }}>Indisponível na loja</Tag>
                : !o.active ? <Tag style={{ marginInlineEnd: 0 }}>Desativada</Tag>
                : o.lastSentAt ? <Tag color="success" style={{ marginInlineEnd: 0 }}>Publicada {dayjs(o.lastSentAt).format('DD/MM HH:mm')}</Tag>
                : <Tag style={{ marginInlineEnd: 0 }}>Na fila</Tag>}
            </Space>
          </Flex>
        ))}
      </div>
    </>
  );
}

/** Aviso de ofertas da campanha com preço desatualizado (ligadas à loja e não conferidas há mais de 24 h). */
function StalePrices({ detail }: { detail: CampaignDetail }) {
  const active = detail.summary.status === 'DRAFT' || detail.summary.status === 'ACTIVE' || detail.summary.status === 'PAUSED';
  const stale = detail.offers.filter((o) => priceFreshness(o)?.stale);
  if (!active || !stale.length) return null;
  return (
    <Alert type="warning" showIcon message={`Preço desatualizado em ${stale.length} oferta(s)`}
      description={`${stale.slice(0, 5).map((o) => o.name).join(', ')}${stale.length > 5 ? ` e mais ${stale.length - 5}` : ''}: preço não conferido nas últimas ${PRICE_STALE_HOURS} h. `
        + 'Use “Atualizar preços” na extensão do Chrome antes da próxima execução.'} />
  );
}
