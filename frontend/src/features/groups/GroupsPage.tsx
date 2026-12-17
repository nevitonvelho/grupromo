import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Alert, App, Button, Card, Empty, Flex, Input, Result, Segmented, Select, Space, Switch, Table, Tag, Tooltip, Typography,
} from 'antd';
import type { TableProps } from 'antd';
import { ReloadOutlined, StarFilled, StarOutlined, TeamOutlined, WhatsAppOutlined } from '@ant-design/icons';
import { useQueryClient } from '@tanstack/react-query';
import dayjs from 'dayjs';
import relativeTime from 'dayjs/plugin/relativeTime';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { formatPhone } from '@/features/whatsapp/api/whatsappApi';
import {
  groupKeys, groupsApi, useGroupMutation, useGroups, useSyncOverview, type Group, type GroupChanges, type GroupFilters,
} from './api/groupsApi';
import { AVAILABILITY_META } from './components/availabilityMeta';
import { SyncStatusBar } from './components/SyncStatusBar';

dayjs.extend(relativeTime);

type View = 'all' | 'active' | 'favorite';

export function GroupsPage() {
  const { message } = App.useApp();
  const client = useQueryClient();
  const [searchInput, setSearchInput] = useState('');
  const [search, setSearch] = useState('');
  const [instanceId, setInstanceId] = useState<string>();
  const [view, setView] = useState<View>('all');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [selected, setSelected] = useState<string[]>([]);
  const [busyId, setBusyId] = useState<string>();
  const [syncingId, setSyncingId] = useState<string>();

  // Busca com atraso para não consultar a cada tecla.
  useEffect(() => {
    const t = setTimeout(() => {
      setSearch(searchInput.trim());
      setPage(0);
    }, 300);
    return () => clearTimeout(t);
  }, [searchInput]);

  const filters: GroupFilters = {
    search: search || undefined,
    instanceId,
    active: view === 'active' ? true : undefined,
    favorite: view === 'favorite' ? true : undefined,
    page,
    size,
  };
  const groups = useGroups(filters);
  const overview = useSyncOverview();
  const instances = useMemo(() => overview.data?.instances ?? [], [overview.data]);
  const connected = instances.filter((i) => i.instanceStatus === 'CONNECTED');
  const running = instances.some((i) => i.syncStatus === 'RUNNING');

  // Quando uma busca termina, recarrega a lista de grupos.
  const wasRunning = useRef(false);
  useEffect(() => {
    if (wasRunning.current && !running) void client.invalidateQueries({ queryKey: ['groups', 'list'] });
    wasRunning.current = running;
  }, [running, client]);

  const sync = useGroupMutation((id?: string) => groupsApi.sync(id));
  const runSync = (id?: string) => {
    setSyncingId(id ?? 'all');
    sync.mutate(id, {
      onSuccess: (data) => client.setQueryData(groupKeys.sync, data),
      onError: (e) => void message.error(errorMessage(e)),
      onSettled: () => setSyncingId(undefined),
    });
  };

  // Números conectados cujos grupos nunca foram buscados: busca automaticamente ao abrir a página.
  const autoSynced = useRef(new Set<string>());
  useEffect(() => {
    for (const i of instances) {
      if (i.instanceStatus === 'CONNECTED' && i.syncStatus === 'NEVER' && !autoSynced.current.has(i.instanceId)) {
        autoSynced.current.add(i.instanceId);
        runSync(i.instanceId);
      }
    }
    // runSync é recriada a cada render; a lista de números é o que importa aqui.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [instances]);

  const update = useGroupMutation(({ id, changes }: { id: string; changes: GroupChanges }) => groupsApi.update(id, changes));
  const bulk = useGroupMutation(({ ids, changes }: { ids: string[]; changes: GroupChanges }) => groupsApi.bulkUpdate(ids, changes));

  const changeOne = async (group: Group, changes: GroupChanges) => {
    setBusyId(group.id);
    try {
      await update.mutateAsync({ id: group.id, changes });
    } catch (e) {
      message.error(errorMessage(e));
    } finally {
      setBusyId(undefined);
    }
  };

  const changeSelected = async (changes: GroupChanges, success: string) => {
    try {
      const result = await bulk.mutateAsync({ ids: selected, changes });
      if (result.skipped > 0) {
        message.warning(`${result.updated} ${result.updated === 1 ? 'grupo atualizado' : 'grupos atualizados'}. ` +
          `${result.skipped} não ${result.skipped === 1 ? 'pôde ser ativado' : 'puderam ser ativados'}: nenhum dos seus números pode publicar neles.`);
      } else {
        message.success(success);
      }
      setSelected([]);
    } catch (e) {
      message.error(errorMessage(e));
    }
  };

  if (overview.isError && problemOf(overview.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes"
      subTitle="Os grupos pertencem às contas dos clientes." />;
  }

  const columns: TableProps<Group>['columns'] = [
    {
      key: 'favorite',
      width: 48,
      render: (_, g) => (
        <Tooltip title={g.favorite ? 'Remover dos favoritos' : 'Favoritar'}>
          <Button type="text" size="small" aria-label={g.favorite ? 'Remover dos favoritos' : 'Favoritar'}
            icon={g.favorite ? <StarFilled style={{ color: '#F59E0B' }} /> : <StarOutlined />}
            disabled={busyId === g.id}
            onClick={() => void changeOne(g, { favorite: !g.favorite })} />
        </Tooltip>
      ),
    },
    {
      title: 'Grupo',
      key: 'name',
      render: (_, g) => (
        <div style={{ minWidth: 200 }}>
          <Typography.Text strong>{g.name}</Typography.Text>
          <Typography.Text type="secondary" copyable={{ text: g.jid, tooltips: ['Copiar identificador', 'Copiado'] }}
            style={{ display: 'block', fontSize: 12 }}>
            {g.jid}
          </Typography.Text>
        </div>
      ),
    },
    {
      title: 'Números',
      key: 'senders',
      render: (_, g) => (
        <Flex gap={4} wrap>
          {g.senders.map((s) => (
            <Tooltip key={s.instanceId} title={
              s.status === 'REMOVED' ? 'Este número não participa mais do grupo.'
                : [formatPhone(s.phoneNumber), s.role !== 'MEMBER' ? 'administrador do grupo' : 'participante',
                  s.instanceStatus !== 'CONNECTED' ? 'número desconectado' : undefined].filter(Boolean).join(' · ')
            }>
              <Tag color={s.status === 'REMOVED' ? undefined : s.canSend ? 'green' : 'orange'}
                style={{ textDecoration: s.status === 'REMOVED' ? 'line-through' : undefined, marginInlineEnd: 0 }}>
                {s.instanceName ?? 'Número'}{s.role !== 'MEMBER' && s.status === 'ACTIVE' ? ' · admin' : ''}
              </Tag>
            </Tooltip>
          ))}
        </Flex>
      ),
    },
    {
      title: 'Participantes',
      key: 'participants',
      width: 120,
      align: 'right',
      render: (_, g) => g.participantsCount?.toLocaleString('pt-BR') ?? '—',
    },
    {
      title: 'Status',
      key: 'availability',
      width: 160,
      render: (_, g) => {
        const meta = AVAILABILITY_META[g.availability];
        return <Tooltip title={meta.hint}><Tag color={meta.color}>{meta.label}</Tag></Tooltip>;
      },
    },
    {
      title: 'Publicações',
      key: 'active',
      width: 120,
      render: (_, g) => {
        const blocked = !g.active && g.availability !== 'AVAILABLE';
        return (
          <Tooltip title={blocked ? AVAILABILITY_META[g.availability].hint
            : g.active ? 'Ativo: pode ser usado em campanhas' : 'Ative para usar em campanhas'}>
            <Switch size="small" checked={g.active} disabled={blocked} loading={busyId === g.id}
              aria-label={`Publicações em ${g.name}`}
              onChange={(checked) => void changeOne(g, { active: checked })} />
          </Tooltip>
        );
      },
    },
    {
      title: 'Sincronizado',
      key: 'synced',
      width: 140,
      render: (_, g) => (g.lastSyncedAt ? (
        <Tooltip title={dayjs(g.lastSyncedAt).format('DD/MM/YYYY HH:mm')}>
          <Typography.Text type="secondary">{dayjs(g.lastSyncedAt).fromNow()}</Typography.Text>
        </Tooltip>
      ) : '—'),
    },
  ];

  const total = overview.data?.totalGroups ?? 0;
  const noNumbers = overview.isSuccess && connected.length === 0 && total === 0;
  const firstSyncInProgress = total === 0 && connected.length > 0;

  return (
    <>
      <PageHeader
        title="Grupos"
        subtitle={overview.data && total > 0
          ? `${total} ${total === 1 ? 'grupo' : 'grupos'} · ${overview.data.activeGroups} ${overview.data.activeGroups === 1 ? 'ativo' : 'ativos'} para publicações`
          : 'Os grupos de que seus números participam, para escolher onde publicar.'}
        actions={connected.length > 0 && (
          <Button icon={<ReloadOutlined />} loading={syncingId === 'all' || running} onClick={() => runSync()}>
            {running ? 'Buscando grupos…' : 'Atualizar grupos'}
          </Button>
        )}
      />

      {noNumbers && (
        <Card>
          <Empty image={<WhatsAppOutlined style={{ fontSize: 56, color: '#16A34A' }} />} styles={{ image: { height: 64 } }}
            description={
              <>
                <div style={{ fontWeight: 600, fontSize: 16, color: '#111827' }}>Conecte um número primeiro</div>
                <div style={{ maxWidth: 420, margin: '4px auto 0' }}>
                  Os grupos aparecem aqui assim que um número de WhatsApp estiver conectado.
                </div>
              </>
            }>
            <Link to="/whatsapp"><Button type="primary">Ir para WhatsApp</Button></Link>
          </Empty>
        </Card>
      )}

      {!noNumbers && <SyncStatusBar instances={instances} syncingId={syncingId} onSync={runSync} />}

      {!noNumbers && !firstSyncInProgress && (
        <Card styles={{ body: { padding: 0 } }}>
          <Flex gap={12} wrap justify="space-between" style={{ padding: 16 }}>
            <Space wrap>
              <Input.Search allowClear placeholder="Pesquisar por nome ou identificador" style={{ width: 300 }}
                value={searchInput} onChange={(e) => setSearchInput(e.target.value)} />
              {instances.length > 1 && (
                <Select allowClear placeholder="Todos os números" style={{ width: 200 }} value={instanceId}
                  onChange={(v) => { setInstanceId(v); setPage(0); }}
                  options={instances.map((i) => ({ value: i.instanceId, label: i.instanceName }))} />
              )}
            </Space>
            <Segmented<View> value={view} onChange={(v) => { setView(v); setPage(0); }}
              options={[{ value: 'all', label: 'Todos' }, { value: 'active', label: 'Ativos' },
                { value: 'favorite', label: 'Favoritos' }]} />
          </Flex>

          {selected.length > 0 && (
            <Flex gap={8} wrap align="center" style={{ padding: '8px 16px', background: '#F0FDF4', borderTop: '1px solid #E5E7EB' }}>
              <Typography.Text strong style={{ marginRight: 8 }}>
                {selected.length} {selected.length === 1 ? 'selecionado' : 'selecionados'}
              </Typography.Text>
              <Button size="small" type="primary" loading={bulk.isPending}
                onClick={() => void changeSelected({ active: true }, 'Grupos ativados para publicações')}>
                Ativar publicações</Button>
              <Button size="small" loading={bulk.isPending}
                onClick={() => void changeSelected({ active: false }, 'Grupos desativados')}>Desativar</Button>
              <Button size="small" icon={<StarOutlined />} loading={bulk.isPending}
                onClick={() => void changeSelected({ favorite: true }, 'Adicionados aos favoritos')}>Favoritar</Button>
              <Button size="small" type="link" onClick={() => setSelected([])}>Limpar seleção</Button>
            </Flex>
          )}

          {groups.isError ? (
            <Alert type="error" showIcon style={{ margin: 16 }} message="Não foi possível carregar os grupos"
              description={errorMessage(groups.error)}
              action={<Button onClick={() => void groups.refetch()}>Tentar novamente</Button>} />
          ) : (
            <Table<Group>
              rowKey="id"
              columns={columns}
              dataSource={groups.data?.items}
              loading={groups.isPending || (groups.isFetching && groups.isPlaceholderData)}
              scroll={{ x: 960 }}
              rowSelection={{ selectedRowKeys: selected, preserveSelectedRowKeys: true,
                onChange: (keys) => setSelected(keys as string[]) }}
              locale={{ emptyText: (
                <Empty image={<TeamOutlined style={{ fontSize: 40, color: '#9CA3AF' }} />} styles={{ image: { height: 48 } }}
                  description={search || view !== 'all' || instanceId
                    ? 'Nenhum grupo encontrado com esses filtros.'
                    : 'Seus números ainda não participam de nenhum grupo.'} />
              ) }}
              pagination={{
                current: page + 1,
                pageSize: size,
                total: groups.data?.total ?? 0,
                showSizeChanger: true,
                pageSizeOptions: [20, 50, 100],
                showTotal: (t) => `${t} ${t === 1 ? 'grupo' : 'grupos'}`,
                onChange: (p, s) => { setPage(s !== size ? 0 : p - 1); setSize(s); },
                style: { paddingInline: 16 },
              }}
            />
          )}
        </Card>
      )}
    </>
  );
}
