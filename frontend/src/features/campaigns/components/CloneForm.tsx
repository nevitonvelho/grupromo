import { useEffect, useState } from 'react';
import { Alert, App, Button, Drawer, Flex, Form, Input, InputNumber, Select, Switch, TimePicker, Typography } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { errorMessage } from '@/shared/api/http';
import { useTemplates } from '@/features/offers/api/offersApi';
import { useGroups } from '@/features/groups/api/groupsApi';
import { useGroupLinks } from '@/features/grouplinks/api/groupLinksApi';
import { formatPhone, useInstances } from '@/features/whatsapp/api/whatsappApi';
import { campaignsApi, useCampaignMutation, usePublishingLimits, type CampaignDetail, type CampaignInput, type NamedRef } from '../api/campaignsApi';

const toTime = (value: string) => dayjs(`2000-01-01T${value}`);
const isLink = (value: string) => value.startsWith('link:');

/** Clonagem: escolhe os grupos acompanhados e para onde vão os produtos, com o link de afiliado da empresa. */
export function CloneForm({ campaign, onClose }: { campaign?: CampaignDetail; onClose: (saved?: CampaignDetail) => void }) {
  const { message } = App.useApp();
  const s = campaign?.summary;
  const [name, setName] = useState(s?.name ?? '');
  const [sources, setSources] = useState<string[]>(campaign?.sources?.map((g) => g.id) ?? []);
  const [targets, setTargets] = useState<string[]>([
    ...(campaign?.links.map((l) => `link:${l.id}`) ?? []), ...(campaign?.groups.map((g) => g.id) ?? [])]);
  const [instanceIds, setInstanceIds] = useState<string[]>(campaign?.instances.map((i) => i.id) ?? []);
  const [perHour, setPerHour] = useState(s?.offersPerRun ?? 5);
  const [useWindow, setUseWindow] = useState(s ? Boolean(s.windowStart) : true);
  const [window, setWindow] = useState<[Dayjs, Dayjs]>([toTime(s?.windowStart ?? '08:00'), toTime(s?.windowEnd ?? '22:00')]);
  const [templateId, setTemplateId] = useState(campaign?.templateId);
  const [body, setBody] = useState(campaign?.messageBody ?? '');
  const templates = useTemplates();
  const instances = useInstances();
  const links = useGroupLinks();
  const limits = usePublishingLimits();

  const standard = templates.data?.find((t) => t.isDefault);
  useEffect(() => {
    if (!campaign && !templateId && !body && standard) {
      // eslint-disable-next-line react-hooks/set-state-in-effect -- preenchimento inicial assim que os modelos chegam
      setTemplateId(standard.id);
      setBody(standard.body);
    }
  }, [campaign, templateId, body, standard]);

  const save = useCampaignMutation((input: CampaignInput) =>
    campaign ? campaignsApi.update(campaign.summary.id, input) : campaignsApi.create(input));
  const missing = !name.trim() ? 'Dê um nome.' : !sources.length ? 'Escolha um grupo para acompanhar.'
    : !targets.length ? 'Escolha onde publicar.' : !instanceIds.length ? 'Escolha um número.' : !body.trim() ? 'Escreva a mensagem.' : undefined;

  const submit = () => save.mutate({
    name: name.trim(), offerIds: [], sourceGroupIds: sources, instanceIds, templateId, messageBody: body,
    groupIds: targets.filter((t) => !isLink(t)), linkIds: targets.filter(isLink).map((t) => t.slice(5)),
    scheduleType: 'CLONE', offersPerRun: perHour,
    windowStart: useWindow ? window[0].format('HH:mm') : undefined, windowEnd: useWindow ? window[1].format('HH:mm') : undefined,
    intervalSeconds: Math.max(s?.intervalSeconds ?? 60, limits.data?.minIntervalSeconds ?? 45),
  }, {
    onSuccess: (saved) => { void message.success(campaign ? 'Clonagem atualizada' : 'Clonagem ligada'); onClose(saved); },
  });

  return (
    <Drawer open onClose={() => onClose()} width="min(640px, 100vw)" title={campaign ? 'Editar clonagem' : 'Clonar ofertas de grupos'}
      footer={<Flex justify="space-between" align="center" gap={12}>
        <Typography.Text type="secondary">{missing}</Typography.Text>
        <Button type="primary" disabled={Boolean(missing)} loading={save.isPending} onClick={submit}>
          {campaign ? 'Salvar' : 'Ligar clonagem'}</Button>
      </Flex>}>
      <Alert type="info" showIcon style={{ marginBottom: 20 }} message="Ofertas da Shopee e do Mercado Livre"
        description="Quando sair um link dessas lojas nos grupos acompanhados, o Grupromo busca o produto na loja e publica com o seu link, a sua mensagem, o preço e a foto do momento. O produto não entra no seu cadastro. Só vale para as lojas conectadas em Configurações → Lojas." />
      {save.isError && <Alert type="error" showIcon style={{ marginBottom: 16 }} message={errorMessage(save.error)} />}
      <Form layout="vertical" component="div">
        <Form.Item label="Nome" htmlFor="clone-name">
          <Input id="clone-name" value={name} maxLength={80} onChange={(e) => setName(e.target.value)} />
        </Form.Item>
        <Form.Item label="Grupos para acompanhar" extra="Um número seu precisa participar deles. Nada é enviado nesses grupos.">
          <GroupSelect label="Grupos para acompanhar" active={false} value={sources} onChange={setSources} known={campaign?.sources} />
        </Form.Item>
        <Form.Item label="Publicar em">
          <GroupSelect label="Publicar em" active value={targets} onChange={setTargets}
            known={campaign?.groups} links={links.data?.map((l) => ({ id: l.id, name: l.name }))} />
        </Form.Item>
        <Form.Item label="Números que publicam">
          <Select mode="multiple" aria-label="Números que publicam" value={instanceIds} onChange={setInstanceIds} optionFilterProp="label"
            options={instances.data?.map((i) => ({ value: i.id, label: i.phoneNumber ? `${i.name} (${formatPhone(i.phoneNumber)})` : i.name }))} />
        </Form.Item>
        <Form.Item label="Máximo de ofertas por hora" extra="As que passarem disso são ignoradas, para não encher os seus grupos.">
          <InputNumber aria-label="Máximo de ofertas por hora" min={1} max={30} value={perHour} onChange={(v) => setPerHour(v ?? 1)} />
        </Form.Item>
        <Form.Item label="Horário" extra={useWindow ? 'Fora desse horário as ofertas são ignoradas.' : undefined}>
          <Flex align="center" gap={12} wrap>
            <Switch checked={useWindow} onChange={setUseWindow} aria-label="Limitar horário" />
            {useWindow ? <TimePicker.RangePicker format="HH:mm" minuteStep={15} value={window} allowClear={false} order={false}
              onChange={(v) => { if (v?.[0] && v[1]) setWindow([v[0], v[1]]); }} /> : 'Qualquer horário'}
          </Flex>
        </Form.Item>
        <Form.Item label="Modelo">
          <Select aria-label="Modelo de mensagem" value={templateId} loading={templates.isLoading} placeholder="Escolha um modelo"
            onChange={(id) => { setTemplateId(id); setBody(templates.data?.find((t) => t.id === id)?.body ?? body); }}
            options={templates.data?.map((t) => ({ value: t.id, label: t.isDefault ? `${t.name} (padrão)` : t.name }))} />
        </Form.Item>
        <Form.Item label="Mensagem">
          <Input.TextArea aria-label="Texto da mensagem" value={body} maxLength={2000} showCount autoSize={{ minRows: 6, maxRows: 16 }}
            onChange={(e) => setBody(e.target.value)} />
        </Form.Item>
      </Form>
    </Drawer>
  );
}

/** Seleção com busca no servidor (a empresa pode ter centenas de grupos). `active`: só os liberados para publicar. */
function GroupSelect({ label, active, value, onChange, known = [], links = [] }: {
  label: string; active: boolean; value: string[]; onChange: (ids: string[]) => void; known?: NamedRef[]; links?: NamedRef[];
}) {
  const [typed, setTyped] = useState('');
  const [search, setSearch] = useState('');
  const [names, setNames] = useState<Record<string, string>>(() => Object.fromEntries(known.map((g) => [g.id, g.name])));
  useEffect(() => {
    const t = setTimeout(() => setSearch(typed.trim()), 300);
    return () => clearTimeout(t);
  }, [typed]);
  const groups = useGroups({ search: search || undefined, active: active || undefined, page: 0, size: 50 });
  const found = (groups.data?.items ?? []).filter((g) => active || !g.active).map((g) => ({
    value: g.id, label: g.name, extra: g.participantsCount ? `${g.participantsCount} participantes` : undefined }));
  const linkOptions = links.filter((l) => l.name.toLowerCase().includes(search.toLowerCase()))
    .map((l) => ({ value: `link:${l.id}`, label: `${l.name} (todos os grupos do link)`, extra: undefined }));
  const listed = new Set([...found, ...linkOptions].map((o) => o.value));
  const chosen = value.filter((id) => !listed.has(id) && (names[id] || isLink(id)))
    .map((id) => ({ value: id, label: names[id] ?? links.find((l) => `link:${l.id}` === id)?.name ?? 'Link', extra: undefined }));
  return (
    <Select mode="multiple" aria-label={label} placeholder="Busque pelo nome" value={value} loading={groups.isFetching}
      filterOption={false} onSearch={setTyped} searchValue={typed} notFoundContent={groups.isFetching ? 'Buscando…' : 'Nenhum grupo encontrado'}
      options={[...linkOptions, ...found, ...chosen]}
      optionRender={(o) => <Flex justify="space-between" gap={12}><span>{o.label}</span>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>{o.data.extra}</Typography.Text></Flex>}
      onChange={(ids, options) => {
        const picked = (Array.isArray(options) ? options : [options]).flatMap((o) => (o?.value ? [[o.value, o.label] as const] : []));
        setNames((n) => ({ ...n, ...Object.fromEntries(picked) }));
        onChange(ids);
      }} />
  );
}
