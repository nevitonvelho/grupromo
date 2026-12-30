import { useEffect, useMemo, useState } from 'react';
import {
  Alert, App, Button, Calendar, Checkbox, DatePicker, Descriptions, Drawer, Empty, Flex, Input, InputNumber, Radio, Segmented, Select, Space,
  Steps, Switch, Table, Tag, TimePicker, Tooltip, Typography,
} from 'antd';
import type { TableProps } from 'antd';
import { PushpinFilled, PushpinOutlined, ShoppingOutlined } from '@ant-design/icons';
import { useQueries } from '@tanstack/react-query';
import dayjs, { type Dayjs } from 'dayjs';
import { imageFormatStyle, useTenantSettings } from '@/features/settings/api/settingsApi';
import { errorMessage, problemOf } from '@/shared/api/http';
import { formatBRL, offersApi, usePreview, useTemplates, useOffers, type Offer } from '@/features/offers/api/offersApi';
import { MediaImage } from '@/features/offers/components/MediaImage';
import { MessagePreview } from '@/features/offers/components/MessagePreview';
import { useGroups, type Group } from '@/features/groups/api/groupsApi';
import { formatPhone, useInstances } from '@/features/whatsapp/api/whatsappApi';
import { groupLinkKeys, groupLinksApi, useGroupLinks } from '@/features/grouplinks/api/groupLinksApi';
import { STATUS_META } from '@/features/whatsapp/components/statusMeta';
import {
  REPEAT_OPTIONS, campaignsApi, estimateRun, formatDuration, offersPerRound, recommendedPerRound, splitRound, repeatLabel, useCampaignMutation, usePublishingLimits,
  type CampaignDetail, type CampaignInput, type CampaignTarget, type ScheduleType,
} from '../api/campaignsApi';
import { CampaignTargets } from './CampaignTargets';
import { CAMPAIGN_STATUS, SCHEDULE_TYPE, nextRunLabel } from './statusMeta';

interface Props {
  /** Campanha a editar (enquanto ainda houver próxima execução). */
  campaign?: CampaignDetail;
  onClose: (saved?: CampaignDetail) => void;
}

interface OfferInfo {
  title: string;
  imageId?: string;
}

const STEPS = ['Ofertas', 'Números', 'Grupos', 'Mensagem', 'Agendamento', 'Revisão'];

const toTime = (value?: string) => (value ? dayjs(`2000-01-01T${value}`) : undefined);

export function CampaignWizard({ campaign, onClose }: Props) {
  const { message } = App.useApp();
  const s = campaign?.summary;
  /** Ainda não publicada: pode ser salva incompleta. */
  const isDraft = !s || s.status === 'DRAFT';
  const [step, setStep] = useState(0);
  const [error, setError] = useState<string>();
  const [name, setName] = useState(s?.name ?? '');
  const [offerIds, setOfferIds] = useState<string[]>(campaign?.offers.map((o) => o.id) ?? []);
  const [offerInfo, setOfferInfo] = useState<Record<string, OfferInfo>>(
    Object.fromEntries(campaign?.offers.map((o) => [o.id, { title: o.name, imageId: o.imageId }]) ?? []));
  const [instanceIds, setInstanceIds] = useState<string[]>(campaign?.instances.map((i) => i.id) ?? []);
  const [groupIds, setGroupIds] = useState<string[]>(campaign?.groups.map((g) => g.id) ?? []);
  const [linkIds, setLinkIds] = useState<string[]>(campaign?.links.map((l) => l.id) ?? []);
  const [templateId, setTemplateId] = useState<string | undefined>(campaign?.templateId);
  const [body, setBody] = useState(campaign?.messageBody ?? '');
  const [scheduleType, setScheduleType] = useState<ScheduleType>(s?.scheduleType === 'NOW' && s.status !== 'DRAFT' ? 'ONCE' : s?.scheduleType ?? 'NOW');
  const [startAt, setStartAt] = useState<Dayjs | null>(() => {
    if (!s || s.scheduleType === 'NOW') return null;
    const at = dayjs(s.startAt);
    return isDraft && at.isBefore(dayjs()) ? null : at; // a data do rascunho já passou: escolher de novo
  });
  const [repeatEvery, setRepeatEvery] = useState<number>(s?.repeatEveryMinutes ?? 240);
  const [endAt, setEndAt] = useState<Dayjs | null>(s?.endAt ? dayjs(s.endAt) : null);
  const [useWindow, setUseWindow] = useState(Boolean(s?.windowStart));
  const [window, setWindow] = useState<[Dayjs, Dayjs]>(
    s?.windowStart && s.windowEnd ? [toTime(s.windowStart)!, toTime(s.windowEnd)!] : [toTime('08:00')!, toTime('22:00')!]);
  // Já publicou e o início não mudou: segue no ritmo atual, sem publicar ao salvar.
  const started = Boolean(s && s.runCount > 0);
  const keepsRhythm = Boolean(started && s?.scheduleType === 'RECURRING' && scheduleType === 'RECURRING'
    && startAt?.isSame(s.startAt));
  const [groupInfo, setGroupInfo] = useState<Record<string, { name: string; participantsCount?: number }>>(
    Object.fromEntries(campaign?.groups.map((g) => [g.id, { name: g.name,
      participantsCount: s?.targets.find((t) => t.id === g.id)?.participantsCount }]) ?? []));
  const limits = usePublishingLimits();
  const [interval, setInterval] = useState<number>(s?.intervalSeconds ?? 60);
  const [perRun, setPerRun] = useState(s?.offersPerRun ?? 10);
  const [pinnedIds, setPinnedIds] = useState<string[]>(campaign?.offers.filter((o) => o.pinned).map((o) => o.id) ?? []);
  const [pinnedPerRun, setPinnedPerRun] = useState(s?.pinnedPerRun ?? 2);
  const [pinnedEvery, setPinnedEvery] = useState(s?.pinnedEveryRuns ?? 1);
  const [mix, setMix] = useState(s?.mixOffers ?? true);
  const recurring = scheduleType === 'RECURRING';
  const pinned = pinnedIds.filter((id) => offerIds.includes(id));
  const templates = useTemplates();

  // Sem campanha em edição, começa pelo modelo padrão da empresa.
  const defaultTemplate = templates.data?.find((t) => t.isDefault);
  useEffect(() => {
    if (!campaign && !templateId && !body && defaultTemplate) {
      // eslint-disable-next-line react-hooks/set-state-in-effect -- preenchimento inicial assim que os modelos chegam
      setTemplateId(defaultTemplate.id);
      setBody(defaultTemplate.body);
    }
  }, [campaign, templateId, body, defaultTemplate]);

  const save = useCampaignMutation((input: CampaignInput) =>
    campaign ? campaignsApi.update(campaign.summary.id, input) : campaignsApi.create(input));

  const minInterval = limits.data?.minIntervalSeconds ?? 45;

  function validate(current: number): string | undefined {
    switch (current) {
      case 0: return offerIds.length === 0 && !isDraft ? 'Escolha ao menos uma oferta.' : undefined;
      case 1: return instanceIds.length === 0 ? 'Escolha ao menos um número.' : undefined;
      case 2: return groupIds.length === 0 && linkIds.length === 0 ? 'Escolha ao menos um grupo ou link de grupos.' : undefined;
      case 3: return body.trim() ? undefined : 'Escreva o texto da mensagem.';
      case 4:
        if (scheduleType === 'ONCE' && (!startAt || startAt.isBefore(dayjs()))) return 'Escolha uma data e hora no futuro.';
        if (scheduleType === 'RECURRING' && endAt && startAt && !endAt.isAfter(startAt)) {
          return 'A data de término precisa ser depois do início.';
        }
        if (scheduleType === 'RECURRING' && endAt && endAt.isBefore(dayjs())) {
          return 'A data de término já passou. Escolha uma data futura ou deixe sem término.';
        }
        if (interval < minInterval) return `O intervalo mínimo entre mensagens é de ${minInterval} segundos.`;
        return undefined;
      case 5: return name.trim() ? undefined : 'Dê um nome à campanha.';
      default: return undefined;
    }
  }

  function next() {
    const problem = validate(step);
    setError(problem);
    if (!problem) setStep(step + 1);
  }

  async function submit(draft: boolean) {
    if (draft && !name.trim()) {
      setStep(5);
      setError('Dê um nome para salvar o rascunho.');
      return;
    }
    for (let i = 0; !draft && i < STEPS.length; i++) {
      const problem = validate(i);
      if (problem) {
        setStep(i);
        setError(problem);
        return;
      }
    }
    setError(undefined);
    const input: CampaignInput = {
      name: name.trim(), offerIds, groupIds, linkIds, instanceIds, templateId, messageBody: body, scheduleType,
      startAt: scheduleType === 'NOW' ? undefined : (startAt ?? dayjs()).toISOString(),
      repeatEveryMinutes: scheduleType === 'RECURRING' ? repeatEvery : undefined,
      endAt: scheduleType === 'RECURRING' && endAt ? endAt.toISOString() : undefined,
      windowStart: useWindow ? window[0].format('HH:mm') : undefined,
      windowEnd: useWindow ? window[1].format('HH:mm') : undefined,
      intervalSeconds: Math.max(interval, minInterval), draft,
      offersPerRun: recurring ? perRun : undefined, pinnedOfferIds: recurring ? pinned : [],
      pinnedPerRun, pinnedEveryRuns: pinnedEvery, mixOffers: mix,
    };
    try {
      const saved = await save.mutateAsync(input);
      message.success(draft ? 'Rascunho salvo. Nada será publicado até você publicar.' : !isDraft ? 'Campanha atualizada' : scheduleType === 'NOW'
        ? 'Campanha publicada. As publicações começam em instantes.' : 'Campanha agendada');
      onClose(saved);
    } catch (e) {
      const problem = problemOf(e);
      setError(problem?.errors ? Object.values(problem.errors).join(' ') : errorMessage(e));
    }
  }

  const links = useGroupLinks();
  const instances = useInstances();
  const linkDetails = useQueries({
    queries: linkIds.map((id) => ({ queryKey: groupLinkKeys.detail(id), queryFn: () => groupLinksApi.get(id) })),
  });
  // Grupos que recebem, sem repetição: os escolhidos e os dos links que já receberam pessoas (o preparado está vazio).
  const targetMap = new Map<string, CampaignTarget>();
  for (const id of groupIds) {
    const saved = s?.targets.find((t) => t.id === id);
    targetMap.set(id, { id, name: groupInfo[id]?.name ?? 'Grupo', participantsCount: groupInfo[id]?.participantsCount,
      active: saved?.active ?? true, direct: true, links: [] });
  }
  for (const { data } of linkDetails) {
    for (const g of data?.groups ?? []) {
      if (g.state !== 'CURRENT' && g.state !== 'FULL') continue;
      const known = targetMap.get(g.id);
      targetMap.set(g.id, { id: g.id, name: g.name, participantsCount: g.participantsCount, active: known?.active ?? true,
        direct: Boolean(known), links: [data!.link.name] });
    }
  }
  const targets = [...targetMap.values()].sort((a, b) => a.name.localeCompare(b.name, 'pt-BR'));
  const perRound = offersPerRound(offerIds.length, pinned.length, recurring ? perRun : undefined, pinnedPerRun);
  const messages = perRound * targets.length;
  const queue = offerIds.length - pinned.length;
  const split = splitRound(offerIds.length, pinned.length, perRun, pinnedPerRun);
  // Com uma oferta por rodada, fixadas e fila se alternam (mesma regra do worker).
  const every = perRun === 1 && queue > 0 ? Math.max(2, pinnedEvery) : pinnedEvery;
  const rounds = Math.ceil(queue / (perRun - split.fixed / every));
  /** De quantas em quantas rodadas a mesma fixada volta. */
  const pinnedCycle = split.fixed > 0 ? Math.ceil(pinned.length / split.fixed) * every : 0;
  const recommended = recommendedPerRound(targets.length, limits.data);
  const estimate = estimateRun(messages, instanceIds.length, interval, limits.data);

  return (
    <Drawer open onClose={() => onClose()} title={campaign ? (isDraft ? 'Editar rascunho' : 'Editar campanha') : 'Nova campanha'}
      width="min(1080px, 100vw)" destroyOnHidden
      footer={
        <Flex justify="space-between">
          <Button onClick={() => (step === 0 ? onClose() : (setError(undefined), setStep(step - 1)))}>
            {step === 0 ? 'Cancelar' : 'Voltar'}
          </Button>
          <Space>
            {isDraft && <Button type={step === STEPS.length - 1 && offerIds.length === 0 ? 'primary' : 'default'}
              loading={save.isPending} onClick={() => void submit(true)}>Salvar rascunho</Button>}
            {step < STEPS.length - 1
              ? <>
                <Button type={isDraft ? 'primary' : 'default'} onClick={next}>Continuar</Button>
                {/* Já publicada: salva de qualquer etapa, sem percorrer o resto */}
                {!isDraft && <Button type="primary" loading={save.isPending} onClick={() => void submit(false)}>Salvar alterações</Button>}
              </>
              : (!isDraft || offerIds.length > 0) && <Button type="primary" loading={save.isPending} onClick={() => void submit(false)}>
                {!isDraft ? 'Salvar alterações' : scheduleType === 'NOW' ? 'Publicar agora' : 'Agendar campanha'}
              </Button>}
          </Space>
        </Flex>
      }>
      <Steps size="small" current={step} items={STEPS.map((title) => ({ title }))} style={{ marginBottom: 24 }}
        onChange={(target) => {
          if (target < step) { setError(undefined); setStep(target); return; }
          for (let i = step; i < target; i++) {
            const problem = validate(i);
            if (problem) { setStep(i); setError(problem); return; }
          }
          setError(undefined);
          setStep(target);
        }} />
      {error && <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} />}
      {isDraft && offerIds.length === 0 && (step === 0 || step === 5) && (
        <Alert type="info" showIcon style={{ marginBottom: 16 }} message="Sem ofertas, a campanha fica como rascunho"
          description="Você pode montar o resto agora e incluir as ofertas depois, aqui ou pela extensão do Chrome. Só campanhas com ofertas podem ser publicadas." />
      )}

      {s && step !== 2 && step < 5 && (
        <div style={{ border: '1px solid #E2E8F0', borderRadius: 8, background: '#F8FAFC', padding: 16, marginBottom: 16 }}>
          <Flex justify="space-between" align="center" wrap gap={8} style={{ marginBottom: 12 }}>
            <Space>
              <Typography.Text strong style={{ fontSize: 16 }}>{s.name}</Typography.Text>
              <Tag color={CAMPAIGN_STATUS[s.status].color}>{CAMPAIGN_STATUS[s.status].label}</Tag>
            </Space>
            {started && <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {s.stats.sent} enviada(s) · {s.stats.pending + s.stats.processing} aguardando · {s.stats.failed} falha(s)
            </Typography.Text>}
          </Flex>
          <Flex gap={32} wrap>
            <div style={{ flex: '1 1 360px' }}>
              <Typography.Text type="secondary" style={{ display: 'block', marginBottom: 6 }}>
                Publica em {targets.length} grupo(s)
              </Typography.Text>
              <CampaignTargets targets={targets} />
            </div>
            <Flex vertical gap={4} style={{ flex: '1 1 360px' }}>
              <div><Typography.Text type="secondary">Números: </Typography.Text>
                {instanceIds.map((id) => instances.data?.find((i) => i.id === id)?.name
                  ?? campaign?.instances.find((i) => i.id === id)?.name ?? 'Número').join(', ') || '—'}</div>
              <div><Typography.Text type="secondary">Agendamento: </Typography.Text>{scheduleText()}</div>
              <div><Typography.Text type="secondary">Janela: </Typography.Text>
                {useWindow ? `${window[0].format('HH:mm')} às ${window[1].format('HH:mm')}` : 'Qualquer horário'}</div>
              {s.nextRunAt && <div><Typography.Text type="secondary">Próxima execução (salva): </Typography.Text>
                {s.status === 'PAUSED' ? 'pausada' : nextRunLabel(s.nextRunAt)}</div>}
              <div><Typography.Text type="secondary">Por execução: </Typography.Text>
                {perRound} oferta(s) × {targets.length} grupo(s) = {messages} publicação(ões)</div>
            </Flex>
          </Flex>
          {started && <Typography.Text type="secondary" style={{ display: 'block', marginTop: 12, fontSize: 12 }}>
            Mude o que quiser e clique em Salvar alterações; não é preciso publicar de novo. O que já foi enviado não muda. O que você incluir entra na próxima execução; envios
            aguardando do que você retirar são cancelados.
          </Typography.Text>}
        </div>
      )}
      {step === 0 && campaign && (
        <RemovableTags label="Ofertas desativadas nesta campanha (retire ou reative para salvar)"
          items={campaign.offers.filter((o) => !o.active && offerIds.includes(o.id))}
          onRemove={(id) => setOfferIds(offerIds.filter((x) => x !== id))} />
      )}
      {step === 0 && <OffersStep selected={offerIds} pinned={pinnedIds} onPin={setPinnedIds} onChange={(ids, rows) => {
        setOfferIds(ids);
        setOfferInfo((prev) => ({ ...prev, ...Object.fromEntries(rows.map((o) => [o.id, { title: o.title, imageId: o.imageId }])) }));
      }} />}
      {step === 1 && <InstancesStep selected={instanceIds} targetIds={targets.map((t) => t.id)} onChange={setInstanceIds} />}
      {step === 2 && (
        <Flex vertical gap={16}>
          <LinksPicker selected={linkIds} instanceIds={instanceIds} onChange={setLinkIds} />
          <RemovableTags label="Grupos desativados nesta campanha (retire ou reative para salvar)"
            items={targets.filter((t) => !t.active && t.direct)}
            onRemove={(id) => setGroupIds(groupIds.filter((x) => x !== id))} />
          <GroupsStep selected={groupIds} targets={targets} instanceIds={instanceIds} onChange={(ids, rows) => {
            setGroupIds(ids);
            setGroupInfo((prev) => ({ ...prev, ...Object.fromEntries(rows.map((g) => [g.id, g])) }));
          }} />
        </Flex>
      )}
      {step === 3 && (
        <MessageStep templateId={templateId} body={body} offerIds={offerIds} offerInfo={offerInfo}
          onTemplate={(id) => {
            setTemplateId(id);
            const t = templates.data?.find((x) => x.id === id);
            if (t) setBody(t.body);
          }}
          onBody={setBody} />
      )}
      {step === 4 && (
        <Flex vertical gap={20} style={{ maxWidth: 640 }}>
          <div>
            <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>Quando publicar</Typography.Text>
            <Radio.Group value={scheduleType} onChange={(e) => setScheduleType(e.target.value as ScheduleType)}
              optionType="button" buttonStyle="solid"
              options={(['NOW', 'ONCE', 'RECURRING'] as ScheduleType[])
                .filter((t) => isDraft || t !== 'NOW')
                .map((t) => ({ value: t, label: SCHEDULE_TYPE[t] }))} />
          </div>
          {started && scheduleType === 'RECURRING' && (
            <Alert type={keepsRhythm ? 'info' : 'warning'} showIcon message={keepsRhythm
              ? `Sem mudar o início, a campanha continua no ritmo atual${s?.nextRunAt ? ` (próxima: ${nextRunLabel(s.nextRunAt)})` : ''}. Mudar a repetição ou a janela recalcula a próxima execução.`
              : startAt?.isAfter(dayjs()) ? 'A próxima execução passa a ser no novo início.'
              : 'Ao salvar, a campanha publica em instantes (ou na próxima abertura da janela).'}
              action={keepsRhythm ? undefined
                : <Button size="small" onClick={() => s && setStartAt(dayjs(s.startAt))}>Manter o início atual</Button>} />
          )}
          {scheduleType !== 'NOW' && (
            <Space wrap size={16} align="start">
              <StartPicker value={startAt} onChange={setStartAt} recurring={scheduleType === 'RECURRING'} />
              {scheduleType === 'RECURRING' && (
                <>
                  <div>
                    <Typography.Text style={{ display: 'block', marginBottom: 4 }}>Esperar entre rodadas</Typography.Text>
                    <Select value={repeatEvery} onChange={setRepeatEvery} options={REPEAT_OPTIONS} style={{ width: 160 }}
                      aria-label="Esperar entre rodadas" />
                  </div>
                  <div>
                    <Typography.Text style={{ display: 'block', marginBottom: 4 }}>Terminar em (opcional)</Typography.Text>
                    <DatePicker showTime={{ format: 'HH:mm' }} format="DD/MM/YYYY HH:mm" value={endAt} onChange={setEndAt}
                      placeholder="Sem término" disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
                      aria-label="Data de término" />
                  </div>
                </>
              )}
            </Space>
          )}
          <Space align="start">
            <Switch checked={mix} onChange={setMix} aria-label="Enviar ofertas sortidas" />
            <div>
              <Typography.Text>Enviar ofertas sortidas</Typography.Text>
              <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
                {mix ? 'Evita produtos parecidos em sequência e alterna as lojas. Sem outra opção na fila, os parecidos podem sair juntos.'
                  : 'Publica na ordem em que as ofertas foram incluídas na campanha.'}
              </Typography.Text>
            </div>
          </Space>
          {recurring && (
            <div>
              <Typography.Text style={{ display: 'block', marginBottom: 4 }}>Ofertas por rodada</Typography.Text>
              <Space wrap>
                {[...new Set([10, 20].filter((n) => n < recommended)), recommended].map((n) => (
                  <Button key={n} type={perRun === n ? 'primary' : 'default'} onClick={() => setPerRun(n)}>
                    {n === recommended ? `Máximo recomendado (${n})` : n}
                  </Button>
                ))}
                <InputNumber min={1} max={100} value={perRun} onChange={(v) => setPerRun(v ?? 10)}
                  aria-label="Ofertas por rodada" style={{ width: 90 }} />
              </Space>
              <Typography.Text type="secondary" style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
                Envia uma mensagem por vez, no intervalo abaixo. Quando a rodada termina, espera {repeatLabel(repeatEvery)} e
                começa a próxima com as ofertas que ainda não saíram.
              </Typography.Text>
              {queue > 0 && <Typography.Text style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
                {queue} oferta(s) na fila: {rounds} rodada(s), ≈ {formatDuration(
                  rounds * estimate.seconds + (rounds - 1) * repeatEvery * 60)} para publicar todas{useWindow ? ', sem contar o tempo fora da janela' : ''}.
              </Typography.Text>}
              {perRun > recommended && <Alert type="warning" showIcon style={{ marginTop: 8 }}
                message={`Acima do recomendado para ${targets.length} grupo(s)`}
                description={`Cada número envia no máximo ${limits.data?.maxPerHour ?? 30} mensagens por hora. O que passar disso espera, e a rodada demora mais.`} />}
            </div>
          )}
          {recurring && pinned.length > 0 && (
            <div>
              <Typography.Text style={{ display: 'block', marginBottom: 4 }}>Ofertas fixadas ({pinned.length})</Typography.Text>
              <Space wrap>
                <InputNumber min={1} max={Math.max(1, perRun - 1)} value={Math.min(pinnedPerRun, Math.max(1, perRun - 1))}
                  onChange={(v) => setPinnedPerRun(v ?? 1)} addonAfter="por rodada" aria-label="Fixadas por rodada" style={{ width: 170 }} />
                <Select value={pinnedEvery} onChange={setPinnedEvery} aria-label="Quando mostrar as fixadas" style={{ width: 200 }}
                  options={[...new Set([1, 2, 3, 4, 5, 10, pinnedEvery])].sort((a, b) => a - b)
                    .map((n) => ({ value: n, label: n === 1 ? 'em toda rodada' : `a cada ${n} rodadas` }))} />
              </Space>
              <Typography.Text type="secondary" style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
                {every > 1 ? `A cada ${every} rodadas, uma sai` : 'Cada rodada sai'} com até {split.fixed} fixada(s)
                {' e '}{perRun - split.fixed} da fila. {pinnedCycle > 1
                  ? `As fixadas se revezam: a mesma volta a cada ${pinnedCycle} rodadas.`
                  : 'A mesma fixada se repete em toda rodada.'}
              </Typography.Text>
              {pinnedCycle === 1 && <Alert type="warning" showIcon style={{ marginTop: 8 }}
                message="Repetir sempre as mesmas ofertas pode cansar o grupo"
                description="Para variar mais, mostre menos fixadas por rodada ou aumente o número de rodadas entre elas." />}
            </div>
          )}
          <div>
            <Checkbox checked={useWindow} onChange={(e) => setUseWindow(e.target.checked)}>
              Publicar somente entre
            </Checkbox>
            <TimePicker.RangePicker format="HH:mm" minuteStep={15} value={window} disabled={!useWindow} allowClear={false}
              order={false} onChange={(v) => v?.[0] && v[1] && setWindow([v[0], v[1]])} style={{ marginLeft: 8 }}
              aria-label="Janela de horário" />
            <Typography.Text type="secondary" style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
              Horário de Brasília. Fora da janela, as publicações esperam a próxima abertura.
            </Typography.Text>
          </div>
          <div>
            <Typography.Text style={{ display: 'block', marginBottom: 4 }}>Intervalo entre mensagens de um mesmo número</Typography.Text>
            <Space>
              <InputNumber min={minInterval} max={3600} value={interval} onChange={(v) => setInterval(v ?? minInterval)}
                addonAfter="segundos" aria-label="Intervalo entre mensagens" />
            </Space>
            <Typography.Text type="secondary" style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
              Mínimo de {minInterval} s. Acrescentamos uma variação aleatória de até 50% para não parecer robô.
            </Typography.Text>
          </div>
          <LimitsNotice messages={messages} numbers={instanceIds.length} estimate={estimate} />
        </Flex>
      )}
      {step === 5 && (
        <Flex vertical gap={16} style={{ maxWidth: 720 }}>
          <div>
            <Typography.Text strong style={{ display: 'block', marginBottom: 4 }}>Nome da campanha</Typography.Text>
            <Input value={name} maxLength={80} showCount onChange={(e) => setName(e.target.value)}
              placeholder="Ex.: Ofertas de Natal" aria-label="Nome da campanha" />
          </div>
          <Descriptions bordered size="small" column={1} items={[
            { key: 'o', label: 'Ofertas', children: offerIds.length === 0 ? 'Nenhuma ainda'
              : `${offerIds.length}: ${titles(offerIds)}` },
            ...(recurring ? [{ key: 'r', label: 'Ofertas por rodada', children: `Até ${perRun}` }] : []),
            ...(recurring && pinned.length ? [{ key: 'f', label: 'Fixadas', children:
              `Até ${split.fixed} por rodada, ${every > 1 ? `a cada ${every} rodadas` : 'em toda rodada'}, em rodízio. ${pinned.length}: ${titles(pinned)}` }] : []),
            { key: 'x', label: 'Ordem', children: mix ? 'Sortida (alterna produtos e lojas)' : 'Na ordem de inclusão' },
            { key: 'g', label: `Publica em (${targets.length} grupo(s))`, children: <CampaignTargets targets={targets} /> },
            ...(linkIds.length ? [{ key: 'l', label: 'Links de grupos', children:
              `${(links.data ?? []).filter((l) => linkIds.includes(l.id)).map((l) => l.name).join(', ')} (grupos novos entram automaticamente)` }] : []),
            { key: 'n', label: 'Números', children: instanceIds.map((id) => instances.data?.find((i) => i.id === id)?.name ?? 'Número').join(', ') },
            { key: 'm', label: 'Publicações por execução', children: messages },
            { key: 's', label: 'Agendamento', children: scheduleText() },
            { key: 'w', label: 'Janela', children: useWindow ? `${window[0].format('HH:mm')} às ${window[1].format('HH:mm')}` : 'Qualquer horário' },
            { key: 'i', label: 'Intervalo', children: `${interval} s entre mensagens de um mesmo número` },
            { key: 'd', label: 'Duração estimada', children: `≈ ${formatDuration(estimate.seconds)} por execução` },
          ]} />
          <LimitsNotice messages={messages} numbers={instanceIds.length} estimate={estimate} />
        </Flex>
      )}
    </Drawer>
  );

  function titles(ids: string[]) {
    const shown = ids.slice(0, 10).map((id) => offerInfo[id]?.title ?? 'Oferta').join(', ');
    return ids.length > 10 ? `${shown} e mais ${ids.length - 10}` : shown;
  }

  function scheduleText() {
    const start = startAt ? startAt.format('DD/MM/YYYY [às] HH:mm') : 'agora';
    if (scheduleType === 'NOW') return 'Publicar agora';
    if (scheduleType === 'ONCE') return `Uma vez, em ${start}`;
    return `Rodadas com ${repeatLabel(repeatEvery)} de espera, começando ${startAt ? `em ${start}` : 'agora'}`
      + (endAt ? ` até ${endAt.format('DD/MM/YYYY HH:mm')}` : ', sem término');
  }
}

/** Itens desativados que continuam na campanha: não aparecem nas tabelas, então são retirados aqui. */
function RemovableTags({ label, items, onRemove }: {
  label: string; items: { id: string; name: string }[]; onRemove: (id: string) => void;
}) {
  if (items.length === 0) return null;
  return (
    <div style={{ marginBottom: 12 }}>
      <Typography.Text type="warning" strong style={{ display: 'block', marginBottom: 4 }}>{label}</Typography.Text>
      <Flex gap={4} wrap style={{ maxHeight: 140, overflowY: 'auto' }}>
        {items.map((i) => (
          <Tag key={i.id} closable={{ 'aria-label': `Retirar ${i.name}` }} title={i.name}
            onClose={(e) => { e.preventDefault(); onRemove(i.id); }}>
            {i.name.length > 50 ? `${i.name.slice(0, 50)}…` : i.name}
          </Tag>
        ))}
      </Flex>
    </div>
  );
}

/** Calendário para escolher o dia + horário. Na recorrência, vazio significa "começar agora". */
function StartPicker({ value, onChange, recurring }: {
  value: Dayjs | null; onChange: (v: Dayjs | null) => void; recurring: boolean;
}) {
  const [month, setMonth] = useState<Dayjs>(value ?? dayjs());
  const time = value ?? dayjs().add(1, 'hour').startOf('hour');
  const pick = (day: Dayjs, at: Dayjs = time) =>
    onChange(day.hour(at.hour()).minute(at.minute()).second(0).millisecond(0));
  return (
    <div>
      <Typography.Text style={{ display: 'block', marginBottom: 4 }}>
        {recurring ? 'Começar em' : 'Dia e horário'}
      </Typography.Text>
      <div style={{ width: 300, border: '1px solid #E2E8F0', borderRadius: 8 }}>
        <Calendar fullscreen={false} value={value ?? month} disabledDate={(d) => d.isBefore(dayjs().startOf('day'))}
          onPanelChange={(d) => setMonth(d)}
          onSelect={(d, { source }) => { if (source === 'date') pick(d); else setMonth(d); }} />
      </div>
      <Space style={{ marginTop: 8 }} wrap>
        <TimePicker format="HH:mm" minuteStep={5} needConfirm={false} allowClear={false} value={value ? time : null}
          placeholder="Horário" aria-label="Horário"
          onChange={(t) => t && pick(value ?? month, t)} />
        {recurring && value && <Button type="link" onClick={() => onChange(null)}>Começar agora</Button>}
      </Space>
      <Typography.Text type={value ? undefined : 'secondary'} style={{ display: 'block', marginTop: 4, fontSize: 12 }}>
        {value ? value.format('dddd, DD/MM/YYYY [às] HH:mm') : recurring ? 'Começa agora' : 'Escolha o dia no calendário'}
      </Typography.Text>
    </div>
  );
}

function LimitsNotice({ messages, numbers, estimate }: {
  messages: number; numbers: number; estimate: ReturnType<typeof estimateRun>;
}) {
  const limits = usePublishingLimits().data;
  if (!limits || messages === 0) return null;
  return (
    <Alert type={estimate.exceedsDaily ? 'warning' : 'info'} showIcon
      message={`${messages} publicação(ões) por execução, ≈ ${estimate.perNumber} por número (${numbers} número(s)). `
        + `Duração estimada: ${formatDuration(estimate.seconds)}.`}
      description={
        <>
          Para proteger seus números, cada um envia no máximo {limits.maxPerHour} mensagens por hora e {limits.maxPerDay} por dia,
          e a mesma oferta não é repetida no mesmo grupo em menos de {limits.repeatGuardHours} h (exceto as fixadas).
          {estimate.exceedsDaily && ' Esta execução passa do limite diário: parte das mensagens fica para o dia seguinte.'}
        </>
      } />
  );
}

function OffersStep({ selected, pinned, onPin, onChange }: {
  selected: string[]; pinned: string[]; onPin: (ids: string[]) => void; onChange: (ids: string[], rows: Offer[]) => void;
}) {
  const { message } = App.useApp();
  const [loadingAll, setLoadingAll] = useState(false);
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [coupons, setCoupons] = useState(false);
  const offers = useOffers({ search: search || undefined, status: 'ACTIVE', coupons, page, size: 10 });
  async function selectAll() {
    setLoadingAll(true);
    try {
      const rows: Offer[] = [];
      for (let p = 0; ; p++) {
        const r = await offersApi.list({ search: search || undefined, status: 'ACTIVE', coupons, page: p, size: 100 });
        rows.push(...r.items);
        if (r.items.length === 0 || rows.length >= r.total) break;
      }
      onChange([...new Set([...selected, ...rows.map((o) => o.id)])], rows);
    } catch (e) {
      message.error(errorMessage(e, 'Não foi possível selecionar todas as ofertas.'));
    } finally {
      setLoadingAll(false);
    }
  }
  const columns: TableProps<Offer>['columns'] = [
    {
      title: 'Oferta', key: 'title',
      render: (_, o) => (
        <Flex gap={10} align="center">
          <div style={{ width: 40, height: 40, borderRadius: 6, overflow: 'hidden', flexShrink: 0, background: '#F1F5F9',
            display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#94A3B8' }}>
            {o.imageId ? <MediaImage id={o.imageId} alt={o.title} style={{ width: 40, height: 40 }} /> : <ShoppingOutlined />}
          </div>
          <Typography.Text>{o.title}</Typography.Text>
        </Flex>
      ),
    },
    { title: 'Loja', key: 'mk', width: 140, render: (_, o) => o.marketplaceLabel },
    coupons ? { title: 'Código', key: 'code', width: 140, render: (_, o) => o.coupon ?? 'Pelo link' }
      : { title: 'Preço', key: 'price', width: 120, render: (_, o) => formatBRL(o.promoPrice) },
    {
      title: 'Fixar', key: 'pin', width: 80, align: 'center',
      render: (_, o) => {
        const on = pinned.includes(o.id) && selected.includes(o.id);
        return (
          <Tooltip title={!selected.includes(o.id) ? 'Selecione a oferta para poder fixar'
            : on ? 'Fixada: repete em rodízio nas rodadas. Clique para soltar' : 'Fixar: repete em rodízio nas rodadas (campanhas recorrentes)'}>
            <Button type="text" size="small" disabled={!selected.includes(o.id)} aria-label={`Fixar ${o.title}`} aria-pressed={on}
              icon={on ? <PushpinFilled style={{ color: '#2563EB' }} /> : <PushpinOutlined />}
              onClick={() => onPin(on ? pinned.filter((id) => id !== o.id) : [...pinned, o.id])} />
          </Tooltip>
        );
      },
    },
  ];
  return (
    <Flex vertical gap={12}>
      <Flex justify="space-between" align="center" wrap gap={8}>
        <Space wrap>
          <Segmented value={coupons} onChange={(v) => { setCoupons(v); setPage(0); }}
            options={[{ value: false, label: 'Produtos' }, { value: true, label: 'Cupons' }]} />
          <Input.Search placeholder={coupons ? 'Buscar cupom' : 'Buscar oferta'} allowClear style={{ maxWidth: 320 }}
            onSearch={(v) => { setSearch(v.trim()); setPage(0); }} />
        </Space>
        <Space wrap>
          <Typography.Text type="secondary">{selected.length} selecionada(s) · só {coupons ? 'cupons ativos' : 'ofertas ativas'} aparecem aqui</Typography.Text>
          <Button size="small" loading={loadingAll} disabled={!offers.data?.total} onClick={() => void selectAll()}>
            Selecionar todas ({offers.data?.total ?? 0})</Button>
          {selected.length > 0 && <Button size="small" onClick={() => onChange([], [])}>Limpar</Button>}
        </Space>
      </Flex>
      <Table rowKey="id" size="small" columns={columns} dataSource={offers.data?.items} loading={offers.isFetching}
        rowSelection={{ selectedRowKeys: selected, preserveSelectedRowKeys: true,
          onChange: (keys, rows) => onChange(keys as string[], rows.filter(Boolean)) }}
        pagination={{ current: page + 1, pageSize: 10, total: offers.data?.total, onChange: (p) => setPage(p - 1),
          showSizeChanger: false }}
        locale={{ emptyText: <Empty description={coupons ? 'Nenhum cupom ativo. Cadastre na tela Cupons.' : 'Nenhuma oferta ativa. Cadastre ofertas na tela Ofertas.'} /> }} />
    </Flex>
  );
}

function InstancesStep({ selected, targetIds, onChange }: {
  selected: string[]; targetIds: string[]; onChange: (ids: string[]) => void;
}) {
  const instances = useInstances();
  const groups = useGroups({ active: true, page: 0, size: 100 });
  const targets = (groups.data?.items ?? []).filter((g) => targetIds.includes(g.id));
  const list = instances.data ?? [];
  if (!instances.isLoading && list.length === 0) {
    return <Empty description="Nenhum número cadastrado. Conecte um número na tela WhatsApp." />;
  }
  return (
    <Flex vertical gap={12} style={{ maxWidth: 640 }}>
      <Typography.Text type="secondary">
        Os números que podem publicar nesta campanha. As mensagens são divididas entre os que participam de cada grupo;
        se um desconectar, os outros assumem. Quem ainda não está no grupo é adicionado e vira administrador
        automaticamente, por outro número seu que já administre o grupo. Verificamos isso o tempo todo. Se o WhatsApp restringir um número, a
        campanha é pausada (não trocamos de número para contornar a restrição).
      </Typography.Text>
      <Checkbox.Group value={selected} onChange={(v) => onChange(v as string[])} style={{ width: '100%' }}>
        <Flex vertical gap={8} style={{ width: '100%' }}>
          {list.map((i) => {
            const meta = STATUS_META[i.status];
            const outside = selected.includes(i.id) ? targets.filter((g) => !participates(g, i.id)) : [];
            const manual = outside.filter((g) => !hasConnectedAdmin(g));
            const auto = outside.filter(hasConnectedAdmin);
            return (
              <Checkbox key={i.id} value={i.id} disabled={i.status === 'RESTRICTED' && !selected.includes(i.id)}
                style={{ border: '1px solid #E2E8F0', borderRadius: 8, padding: '10px 12px', width: '100%' }}>
                <Space size={12}>
                  <Typography.Text strong>{i.name}</Typography.Text>
                  <Typography.Text type="secondary">{formatPhone(i.phoneNumber) ?? 'sem número'}</Typography.Text>
                  <Tag color={meta.color}>{meta.label}</Tag>
                </Space>
                {auto.length > 0 && <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
                  Ainda não está em {groupNames(auto)}. {i.status === 'CONNECTED' ? 'Depois de salvar, será adicionado e vira administrador.'
                    : 'Será adicionado quando estiver conectado.'}
                </Typography.Text>}
                {manual.length > 0 && <Typography.Text type="warning" style={{ display: 'block', fontSize: 12 }}>
                  Não está em {groupNames(manual)}, e nenhum número seu conectado administra {manual.length > 1 ? 'esses grupos' : 'esse grupo'}.
                  Adicione pelo WhatsApp.
                </Typography.Text>}
              </Checkbox>
            );
          })}
        </Flex>
      </Checkbox.Group>
      {list.some((i) => selected.includes(i.id) && i.status !== 'CONNECTED') && (
        <Alert type="warning" showIcon message="Números desconectados não publicam: as publicações deles esperam a reconexão e, depois de algumas tentativas, falham." />
      )}
    </Flex>
  );
}

/** Links de grupos: a campanha publica em todos os grupos da sequência, inclusive nos criados depois. */
function LinksPicker({ selected, instanceIds, onChange }: {
  selected: string[]; instanceIds: string[]; onChange: (ids: string[]) => void;
}) {
  const links = useGroupLinks();
  const list = (links.data ?? []).filter((l) => l.enabled || selected.includes(l.id));
  if (list.length === 0) return null;
  return (
    <div>
      <Typography.Text strong style={{ display: 'block' }}>Links de grupos</Typography.Text>
      <Typography.Text type="secondary" style={{ display: 'block', marginBottom: 8, fontSize: 12 }}>
        Publica em todos os grupos da sequência que já receberam pessoas, inclusive nos que forem criados depois.
      </Typography.Text>
      <Checkbox.Group value={selected} onChange={(v) => onChange(v as string[])}>
        <Flex gap={8} wrap>
          {list.map((l) => {
            const allowed = l.instanceId ? instanceIds.includes(l.instanceId) : false;
            return (
              <Tooltip key={l.id} title={allowed || selected.includes(l.id) ? undefined
                : `Escolha o número “${l.instanceName ?? ''}”, que administra estes grupos, na etapa Números.`}>
                <Checkbox value={l.id} disabled={!allowed && !selected.includes(l.id)}
                  style={{ border: '1px solid #E2E8F0', borderRadius: 8, padding: '8px 12px' }}>
                  {l.name} <Typography.Text type="secondary">({l.groupsCount} grupo(s))</Typography.Text>
                </Checkbox>
              </Tooltip>
            );
          })}
        </Flex>
      </Checkbox.Group>
    </div>
  );
}

const participates = (g: Group, instanceId: string) =>
  g.senders.some((s) => s.instanceId === instanceId && s.status === 'ACTIVE');

/** Há um número conectado da empresa que pode adicionar e promover os outros. */
const hasConnectedAdmin = (g: Group) =>
  g.senders.some((s) => s.status === 'ACTIVE' && s.role !== 'MEMBER' && s.instanceStatus === 'CONNECTED');

function groupNames(groups: Group[]) {
  const names = groups.slice(0, 3).map((g) => g.name).join(', ');
  return groups.length > 3 ? `${names} e mais ${groups.length - 3}` : names;
}

/** Participante comum que outro número conectado da empresa, já administrador, vai promover. */
function willBeAdmin(g: Group, s: Group['senders'][number]) {
  return s.status === 'ACTIVE' && s.role === 'MEMBER' && hasConnectedAdmin(g);
}

function GroupsStep({ selected, targets, instanceIds, onChange }: {
  /** Escolhidos diretamente; os que vêm dos links aparecem marcados e travados. */
  selected: string[]; targets: CampaignTarget[]; instanceIds: string[]; onChange: (ids: string[], rows: Group[]) => void;
}) {
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const groups = useGroups({ search: search || undefined, active: true, page, size: 20 });
  const linkOf = new Map(targets.filter((t) => t.links.length > 0).map((t) => [t.id, t.links.join(', ')]));
  const reachable = useMemo(() => (g: Group) =>
    g.senders.filter((s) => instanceIds.includes(s.instanceId) && (s.canSend || willBeAdmin(g, s))), [instanceIds]);
  const columns: TableProps<Group>['columns'] = [
    { title: 'Grupo', key: 'name', render: (_, g) => (
      <Space size={8} wrap>
        <Typography.Text>{g.name}</Typography.Text>
        {linkOf.has(g.id) && <Tooltip title="Já entra pelo link. Para retirar, desmarque o link acima.">
          <Tag color="blue">pelo link {linkOf.get(g.id)}</Tag></Tooltip>}
      </Space>
    ) },
    { title: 'Participantes', key: 'p', width: 120, render: (_, g) => g.participantsCount ?? '—' },
    {
      title: 'Publica por', key: 's', width: 260,
      render: (_, g) => {
        const senders = reachable(g);
        return senders.length
          ? <Space size={4} wrap>{senders.map((s) => <Tag key={s.instanceId}>{s.instanceName}{willBeAdmin(g, s) ? ' · vai virar admin' : ''}</Tag>)}</Space>
          : <Tooltip title="Nenhum dos números escolhidos participa deste grupo (ou não é administrador em grupo só de admins).">
            <Typography.Text type="secondary">Nenhum número escolhido</Typography.Text>
          </Tooltip>;
      },
    },
  ];
  return (
    <Flex vertical gap={12}>
      <Flex justify="space-between" align="center" wrap gap={8}>
        <Input.Search placeholder="Buscar grupo" allowClear style={{ maxWidth: 320 }}
          onSearch={(v) => { setSearch(v.trim()); setPage(0); }} />
        <Typography.Text strong>Publica em {targets.filter((t) => t.active).length} grupo(s)</Typography.Text>
      </Flex>
      <Typography.Text type="secondary">
        Marque outros grupos, se quiser. Aparecem só os ativados para publicações na tela Grupos.
      </Typography.Text>
      <Table rowKey="id" size="small" columns={columns} dataSource={groups.data?.items} loading={groups.isFetching}
        rowSelection={{ selectedRowKeys: [...new Set([...selected, ...linkOf.keys()])], preserveSelectedRowKeys: true,
          onChange: (keys, rows) => onChange((keys as string[]).filter((k) => selected.includes(k) || !linkOf.has(k)), rows.filter(Boolean)),
          getCheckboxProps: (g) => ({ disabled: linkOf.has(g.id) || !selected.includes(g.id) && reachable(g).length === 0 }) }}
        pagination={{ current: page + 1, pageSize: 20, total: groups.data?.total, onChange: (p) => setPage(p - 1),
          showSizeChanger: false }}
        locale={{ emptyText: <Empty description="Nenhum grupo ativo. Ative grupos para publicações na tela Grupos." /> }} />
    </Flex>
  );
}

function MessageStep({ templateId, body, offerIds, offerInfo, onTemplate, onBody }: {
  templateId?: string; body: string; offerIds: string[]; offerInfo: Record<string, OfferInfo>;
  onTemplate: (id: string) => void; onBody: (body: string) => void;
}) {
  const templates = useTemplates();
  const [previewOffer, setPreviewOffer] = useState(offerIds[0]);
  const offerId = previewOffer && offerIds.includes(previewOffer) ? previewOffer : offerIds[0];
  const settings = useTenantSettings();
  const preview = usePreview(body.trim() ? { body, offerId } : null);
  const current = offerId ? offerInfo[offerId] : undefined;
  return (
    <Flex gap={24} wrap>
      <Flex vertical gap={12} style={{ flex: '1 1 380px' }}>
        <div>
          <Typography.Text strong style={{ display: 'block', marginBottom: 4 }}>Modelo</Typography.Text>
          <Select value={templateId} onChange={onTemplate} style={{ width: '100%' }} loading={templates.isLoading}
            placeholder="Escolha um modelo" aria-label="Modelo de mensagem"
            options={templates.data?.map((t) => ({ value: t.id, label: t.isDefault ? `${t.name} (padrão)` : t.name }))} />
        </div>
        <div>
          <Typography.Text strong style={{ display: 'block', marginBottom: 4 }}>Texto da campanha</Typography.Text>
          <Input.TextArea value={body} onChange={(e) => onBody(e.target.value)} autoSize={{ minRows: 10, maxRows: 20 }}
            maxLength={2000} showCount aria-label="Texto da mensagem" />
          <Typography.Text type="secondary" style={{ display: 'block', marginTop: 24, fontSize: 12 }}>
            Alterações aqui valem só para esta campanha; o modelo não muda. Variáveis como {'{titulo}'} e
            {' {preco_promocional}'} são preenchidas com os dados de cada oferta.
          </Typography.Text>
        </div>
      </Flex>
      <Flex vertical gap={8} style={{ flex: '1 1 340px' }}>
        <Flex justify="space-between" align="center" gap={8}>
          <Typography.Text strong>Prévia</Typography.Text>
          {offerIds.length > 1 && (
            <Select size="small" value={offerId} onChange={setPreviewOffer} style={{ maxWidth: 240 }}
              aria-label="Oferta da prévia"
              options={offerIds.map((id) => ({ value: id, label: offerInfo[id]?.title ?? 'Oferta' }))} />
          )}
        </Flex>
        <MessagePreview preview={body.trim() ? preview.data : undefined} loading={preview.isFetching}
          image={current?.imageId
            ? <MediaImage key={current.imageId} id={current.imageId} alt={current.title} style={imageFormatStyle(settings.data?.imageFormat)} />
            : undefined}
          error={!body.trim() ? 'Escreva o texto da mensagem.' : preview.isError ? errorMessage(preview.error) : undefined} />
      </Flex>
    </Flex>
  );
}
