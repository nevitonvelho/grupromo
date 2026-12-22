import { useMemo, useState } from 'react';
import {
  Alert, App, Button, Checkbox, Col, Drawer, Flex, Input, InputNumber, Radio, Row, Segmented, Select, Space, Switch, Typography, Upload,
} from 'antd';
import { DeleteOutlined, UploadOutlined } from '@ant-design/icons';
import { errorMessage, problemOf } from '@/shared/api/http';
import { offersApi } from '@/features/offers/api/offersApi';
import { MediaImage } from '@/features/offers/components/MediaImage';
import { normalizeImage } from '@/features/offers/components/normalizeImage';
import { useGroups } from '@/features/groups/api/groupsApi';
import { formatPhone, useInstances } from '@/features/whatsapp/api/whatsappApi';
import {
  GROUP_SETTING, groupLinksApi, groupName, useGroupLinkMutation, type GroupLink, type GroupSetting, type GroupLinkDetail, type GroupLinkInput, type NumberPosition,
} from '../api/groupLinksApi';

const SETTINGS = Object.keys(GROUP_SETTING) as GroupSetting[];

interface Props {
  link?: GroupLink;
  onClose: (saved?: GroupLinkDetail) => void;
}

/** Cadastro/edição de um link com rotação de grupos. Montado só enquanto aberto. */
export function GroupLinkFormDrawer({ link, onClose }: Props) {
  const { message } = App.useApp();
  const instances = useInstances();
  const [name, setName] = useState(link?.name ?? '');
  const [slug, setSlug] = useState(link?.slug ?? '');
  const [instanceId, setInstanceId] = useState<string | undefined>(link?.instanceId);
  const [max, setMax] = useState(link?.maxParticipants ?? 1000);
  const [prepareAt, setPrepareAt] = useState(link?.prepareAt ?? 950);
  const [switchAt, setSwitchAt] = useState(link?.switchAt ?? 990);
  const [description, setDescription] = useState(link?.description ?? '');
  const [onlyAdmins, setOnlyAdmins] = useState(link?.onlyAdmins ?? true);
  const [onlyAdminsEdit, setOnlyAdminsEdit] = useState(link?.onlyAdminsEdit ?? true);
  const [membersInvite, setMembersInvite] = useState(link?.membersInvite ?? true);
  const [imageId, setImageId] = useState<string | undefined>(link?.imageId);
  const [phones, setPhones] = useState<string[]>(link?.extraPhones ?? []);
  const [participantIds, setParticipantIds] = useState<string[]>(link?.participantInstanceIds ?? []);
  const [promote, setPromote] = useState(link?.promoteParticipants ?? false);
  const [position, setPosition] = useState<NumberPosition>(link?.numberPosition ?? 'SUFFIX');
  const [startSeq, setStartSeq] = useState(link?.startSeq ?? 1);
  const started = Boolean(link && link.groupsCount > 0);
  const firstSeq = started ? link!.nextSeq : startSeq;
  // O que mudou no formulário vem marcado para aplicar também aos grupos existentes; a escolha manual prevalece.
  const changed: Record<GroupSetting, boolean> = {
    NAME: name.trim() !== link?.name || position !== link?.numberPosition,
    DESCRIPTION: description.trim() !== (link?.description ?? ''),
    PICTURE: imageId !== link?.imageId,
    ONLY_ADMINS: onlyAdmins !== link?.onlyAdmins,
    ONLY_ADMINS_EDIT: onlyAdminsEdit !== link?.onlyAdminsEdit,
    MEMBERS_INVITE: membersInvite !== link?.membersInvite,
  };
  // O WhatsApp (via Evolution) só permite trocar descrição e foto, não apagar.
  const applicable: Record<GroupSetting, boolean> = {
    NAME: true, DESCRIPTION: Boolean(description.trim()), PICTURE: Boolean(imageId), ONLY_ADMINS: true, ONLY_ADMINS_EDIT: true,
    MEMBERS_INVITE: true,
  };
  const [applyChoice, setApplyChoice] = useState<Partial<Record<GroupSetting, boolean>>>({});
  const applyToExisting = started
    ? SETTINGS.filter((s) => applicable[s] && (applyChoice[s] ?? changed[s])) : [];
  const baseName = name.trim() || 'Nome';
  const [start, setStart] = useState<'new' | 'existing'>('new');
  const [existingGroupId, setExistingGroupId] = useState<string>();
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string>();
  const save = useGroupLinkMutation((input: GroupLinkInput) =>
    link ? groupLinksApi.update(link.id, input) : groupLinksApi.create(input));

  const connected = (instances.data ?? []).filter((i) => i.status === 'CONNECTED');
  const others = (instances.data ?? []).filter((i) => i.id !== instanceId);
  const chosen = participantIds.filter((id) => id !== instanceId);
  const chosenConnected = connected.filter((i) => chosen.includes(i.id));
  const groups = useGroups({ instanceId, page: 0, size: 100 });
  const adminGroups = useMemo(() => (groups.data?.items ?? []).filter((g) =>
    g.senders.some((s) => s.instanceId === instanceId && s.status === 'ACTIVE' && s.role !== 'MEMBER')), [groups.data, instanceId]);

  async function upload(file: File) {
    setUploading(true);
    try {
      const { blob, name: fileName } = await normalizeImage(file);
      setImageId((await offersApi.uploadImage(blob, fileName)).id);
    } catch (e) {
      message.error(errorMessage(e, 'Não foi possível enviar a imagem.'));
    } finally {
      setUploading(false);
    }
  }

  function validate(): string | undefined {
    if (!name.trim()) return 'Informe o nome dos grupos.';
    if (!instanceId) return 'Escolha o número que administra os grupos.';
    if (!(prepareAt < switchAt && switchAt <= max)) {
      return 'Use: criar o próximo grupo < trocar o link ≤ limite de participantes.';
    }
    if (!link && start === 'existing' && !existingGroupId) return 'Escolha o grupo existente.';
    if (phones.some((p) => !/^\d{10,15}$/.test(p))) return 'Telefones com DDI e DDD, só números (ex.: 5546999990000).';
    if (start === 'new' && chosenConnected.length === 0 && phones.length === 0) {
      return 'O WhatsApp exige ao menos um participante além do número que cria o grupo. Escolha um dos seus números (conectado) ou informe um telefone.';
    }
    return undefined;
  }

  async function submit() {
    const problem = validate();
    setError(problem);
    if (problem) return;
    try {
      const saved = await save.mutateAsync({
        name: name.trim(), slug: slug.trim() || undefined, instanceId: instanceId!, maxParticipants: max, prepareAt, switchAt,
        description: description.trim() || undefined, onlyAdmins, onlyAdminsEdit, membersInvite, imageId, extraPhones: phones,
        participantInstanceIds: chosen, promoteParticipants: promote, numberPosition: position, startSeq,
        existingGroupId: !link && start === 'existing' ? existingGroupId : undefined,
        applyToExisting,
      });
      message.success(!link ? 'Link criado' : applyToExisting.length > 0
        ? 'Link atualizado. Os grupos existentes serão alterados aos poucos.' : 'Link atualizado');
      onClose(saved);
    } catch (e) {
      const p = problemOf(e);
      setError(p?.errors ? Object.values(p.errors).join(' ') : errorMessage(e));
    }
  }

  const label = (text: string, hint?: string) => (
    <div style={{ marginBottom: 4 }}>
      <Typography.Text strong>{text}</Typography.Text>
      {hint && <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>{hint}</Typography.Text>}
    </div>
  );

  return (
    <Drawer open onClose={() => onClose()} width="min(760px, 100vw)" destroyOnHidden
      title={link ? 'Editar link de grupos' : 'Novo link de grupos'}
      extra={<Space>
        <Button onClick={() => onClose()}>Cancelar</Button>
        <Button type="primary" loading={save.isPending} disabled={uploading} onClick={() => void submit()}>
          {link ? 'Salvar' : save.isPending ? 'Criando grupo…' : 'Criar link'}
        </Button>
      </Space>}>
      <Flex vertical gap={20}>
        {error && <Alert type="error" showIcon message={error} />}
        {link && (
          <Alert type="info" showIcon message="As alterações valem para os próximos grupos criados."
            description={started && (
              <Flex vertical gap={6}>
                <Typography.Text>Aplicar também aos grupos que já existem ({link.groupsCount}):</Typography.Text>
                <Flex wrap gap={8}>
                  {SETTINGS.map((s) => (
                    <Checkbox key={s} checked={applyToExisting.includes(s)} disabled={!applicable[s]}
                      onChange={(e) => setApplyChoice((c) => ({ ...c, [s]: e.target.checked }))}>
                      {GROUP_SETTING[s]}
                    </Checkbox>
                  ))}
                </Flex>
                {(!applicable.DESCRIPTION || !applicable.PICTURE) && (
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    Descrição e foto só podem ser trocadas nos grupos existentes; para apagar, use o WhatsApp.
                  </Typography.Text>
                )}
              </Flex>
            )} />
        )}
        <Row gutter={16}>
          <Col xs={24} md={14}>
            {label('Nome dos grupos')}
            <Input value={name} maxLength={70} onChange={(e) => setName(e.target.value)} placeholder="Ex.: Ofertas Tech"
              aria-label="Nome dos grupos" />
          </Col>
          <Col xs={24} md={10}>
            {label('Número administrador')}
            <Select value={instanceId} onChange={(v) => { setInstanceId(v); setExistingGroupId(undefined); }}
              style={{ width: '100%' }} placeholder="Escolha" aria-label="Número administrador"
              options={(instances.data ?? []).map((i) => ({
                value: i.id, disabled: i.status !== 'CONNECTED',
                label: `${i.name}${i.phoneNumber ? ` · ${formatPhone(i.phoneNumber)}` : ''}${i.status !== 'CONNECTED' ? ' (desconectado)' : ''}`,
              }))} />
          </Col>
        </Row>

        <div>
          {label('Numeração dos grupos')}
          <Flex gap={16} wrap align="flex-end">
            <div>
              <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>Posição do número</Typography.Text>
              <Segmented value={position} onChange={(v) => setPosition(v as NumberPosition)} options={[
                { value: 'SUFFIX', label: 'No final' },
                { value: 'PREFIX', label: 'No início' },
              ]} />
            </div>
            <div>
              <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>Começar no número</Typography.Text>
              <InputNumber min={1} max={9999} precision={0} value={started ? link!.startSeq : startSeq} disabled={started}
                onChange={(v) => setStartSeq(v ?? 1)} style={{ width: 120 }} aria-label="Começar no número" />
            </div>
          </Flex>
          <Typography.Text type="secondary" style={{ display: 'block', marginTop: 6, fontSize: 12 }}>
            {started
              ? `A sequência já começou; os próximos serão “${groupName(baseName, position, firstSeq)}”, “${groupName(baseName, position, firstSeq + 1)}”…`
              : `Os grupos serão “${groupName(baseName, position, firstSeq)}”, “${groupName(baseName, position, firstSeq + 1)}”, “${groupName(baseName, position, firstSeq + 2)}”…`}
          </Typography.Text>
        </div>

        {!link && (
          <div>
            {label('Primeiro grupo')}
            <Radio.Group value={start} onChange={(e) => setStart(e.target.value as 'new' | 'existing')} options={[
              { value: 'new', label: `Criar “${groupName(baseName, position, startSeq)}”` },
              { value: 'existing', label: 'Usar um grupo que já existe' },
            ]} />
            {start === 'existing' && (
              <Select showSearch optionFilterProp="label" value={existingGroupId} onChange={setExistingGroupId}
                style={{ width: '100%', marginTop: 8 }} placeholder={instanceId ? 'Grupos em que o número é administrador' : 'Escolha o número primeiro'}
                disabled={!instanceId} loading={groups.isFetching} aria-label="Grupo existente"
                notFoundContent="O número não é administrador de nenhum grupo"
                options={adminGroups.map((g) => ({ value: g.id, label: `${g.name} (${g.participantsCount ?? '?'} participantes)` }))} />
            )}
          </div>
        )}

        <div>
          {label('Limites', 'O total de participantes chega com alguns segundos de atraso; deixe uma folga para picos de entrada.')}
          <Row gutter={12}>
            <Col xs={24} sm={8}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>Limite do grupo</Typography.Text>
              <InputNumber min={10} max={1024} value={max} onChange={(v) => setMax(v ?? 1000)} style={{ width: '100%' }}
                aria-label="Limite do grupo" />
            </Col>
            <Col xs={24} sm={8}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>Criar o próximo grupo em</Typography.Text>
              <InputNumber min={1} max={max - 1} value={prepareAt} onChange={(v) => setPrepareAt(v ?? 1)} style={{ width: '100%' }}
                aria-label="Criar o próximo grupo em" />
            </Col>
            <Col xs={24} sm={8}>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>Trocar o link em</Typography.Text>
              <InputNumber min={2} max={max} value={switchAt} onChange={(v) => setSwitchAt(v ?? 2)} style={{ width: '100%' }}
                aria-label="Trocar o link em" />
            </Col>
          </Row>
          <Typography.Text type="secondary" style={{ display: 'block', marginTop: 6, fontSize: 12 }}>
            Quando o grupo atual tiver {prepareAt} pessoas, o próximo já é criado; com {switchAt}, o link passa a levar ao novo grupo.
            O WhatsApp permite até 1024 participantes por grupo.
          </Typography.Text>
        </div>

        <div>
          {label('Configuração dos grupos')}
          <Flex vertical gap={12}>
            <Space>
              <Switch checked={onlyAdmins} onChange={setOnlyAdmins} aria-label="Só administradores enviam" />
              <Typography.Text>Só administradores enviam mensagens</Typography.Text>
            </Space>
            <Space>
              <Switch checked={onlyAdminsEdit} onChange={setOnlyAdminsEdit} aria-label="Só administradores editam os dados do grupo" />
              <Typography.Text>Só administradores editam nome, foto e descrição</Typography.Text>
            </Space>
            <Space align="start">
              <Switch checked={membersInvite} onChange={setMembersInvite} aria-label="Qualquer participante pode convidar" />
              <div>
                <Typography.Text>Qualquer participante pode adicionar pessoas e compartilhar o convite</Typography.Text>
                <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
                  O convite do WhatsApp leva só a este grupo, mesmo cheio. Para a troca automática de grupo, divulgue o link do Grupromo.
                </Typography.Text>
              </div>
            </Space>
            <Input.TextArea value={description} onChange={(e) => setDescription(e.target.value)} maxLength={2000}
              autoSize={{ minRows: 3, maxRows: 8 }} placeholder="Descrição do grupo (opcional): regras, avisos…" aria-label="Descrição" />
            <Flex gap={12} align="center">
              <div style={{ width: 64, height: 64, borderRadius: '50%', overflow: 'hidden', background: '#F1F5F9', flexShrink: 0 }}>
                {imageId && <MediaImage key={imageId} id={imageId} alt="Foto do grupo" style={{ width: 64, height: 64 }} />}
              </div>
              <Upload accept="image/*" showUploadList={false} beforeUpload={(file) => { void upload(file); return false; }}>
                <Button icon={<UploadOutlined />} loading={uploading}>{imageId ? 'Trocar foto' : 'Foto do grupo (opcional)'}</Button>
              </Upload>
              {imageId && <Button type="text" danger icon={<DeleteOutlined />} aria-label="Remover foto" onClick={() => setImageId(undefined)} />}
            </Flex>
          </Flex>
        </div>

        <div>
          {label('Participantes iniciais', 'O WhatsApp só cria grupos com ao menos um participante além do criador. Escolha quem entra em cada grupo novo.')}
          {others.length > 0 && (
            <Checkbox.Group value={chosen} onChange={(v) => setParticipantIds(v as string[])} style={{ marginBottom: 8 }}
              options={others.map((i) => ({
                value: i.id,
                label: `${i.name}${i.phoneNumber ? ` · ${formatPhone(i.phoneNumber)}` : ''}${i.status !== 'CONNECTED' ? ' (desconectado)' : ''}`,
              }))} />
          )}
          <Select mode="tags" value={phones} onChange={(v) => setPhones(v.map((p) => p.replace(/\D/g, '')).filter(Boolean))}
            style={{ width: '100%' }} tokenSeparators={[',', ' ', ';']} open={false} suffixIcon={null}
            placeholder="Telefones extras com DDI e DDD (ex.: 5546999990000)" aria-label="Telefones extras" />
          <Space style={{ marginTop: 8 }}>
            <Switch size="small" checked={promote} onChange={setPromote} aria-label="Participantes viram administradores" />
            <Typography.Text>Participantes iniciais viram administradores</Typography.Text>
          </Space>
          <Typography.Text type="secondary" style={{ display: 'block', fontSize: 12 }}>
            {promote
              ? 'Eles poderão gerenciar o grupo e servir de número alternativo para publicar.'
              : 'Eles entram como participantes comuns; só o número administrador gerencia o grupo.'}
          </Typography.Text>
        </div>

        <div>
          {label('Endereço do link (opcional)', 'Deixe vazio para gerar automaticamente. Se trocar depois, o link antigo para de funcionar.')}
          <Input addonBefore={`${window.location.origin}/g/`} value={slug} maxLength={60}
            onChange={(e) => setSlug(e.target.value.toLowerCase().replace(/[^a-z0-9-]/g, '-'))}
            placeholder="ofertas-tech" aria-label="Endereço do link" />
        </div>
      </Flex>
    </Drawer>
  );
}
