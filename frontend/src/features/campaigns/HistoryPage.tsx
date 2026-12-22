import { useState } from 'react';
import { Button, DatePicker, Flex, Input, Result, Segmented, Select } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue';
import { useGroups } from '@/features/groups/api/groupsApi';
import { useInstances } from '@/features/whatsapp/api/whatsappApi';
import { useCampaigns, usePublications, type PublicationStatus } from './api/campaignsApi';
import { PublicationsTable } from './components/PublicationsTable';

const STATUS_TABS: { value: PublicationStatus; label: string }[] = [
  { value: 'SENT', label: 'Enviadas' },
  { value: 'PENDING', label: 'Aguardando' },
  { value: 'CANCELLED', label: 'Canceladas' },
  { value: 'FAILED', label: 'Falharam' },
];

/** Histórico de todas as publicações, com filtros. */
export function HistoryPage() {
  const [status, setStatus] = useState<PublicationStatus>();
  const [searchInput, setSearchInput] = useState('');
  const search = useDebouncedValue(searchInput.trim(), 300);
  const [campaignId, setCampaignId] = useState<string>();
  const [groupId, setGroupId] = useState<string>();
  const [groupSearch, setGroupSearch] = useState('');
  const [instanceId, setInstanceId] = useState<string>();
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const instances = useInstances();
  const campaigns = useCampaigns({ view: 'ALL', page: 0, size: 100 });
  const groups = useGroups({ search: groupSearch || undefined, page: 0, size: 50 });
  const publications = usePublications({
    status, campaignId, instanceId, groupId, search: search || undefined, page, size,
    from: range?.[0]?.startOf('day').toISOString(),
    to: range?.[1]?.add(1, 'day').startOf('day').toISOString(),
  });
  const reset = () => setPage(0);

  if (publications.isError && problemOf(publications.error)?.code === 'tenant-required') {
    return <Result status="info" title="Disponível para contas de clientes" />;
  }

  const counts = publications.data?.counts;
  const withCount = (label: string, n?: number) => (n === undefined ? label : `${label} (${n.toLocaleString('pt-BR')})`);
  const filtered = Boolean(searchInput || campaignId || groupId || instanceId || range);
  const clear = () => {
    setSearchInput('');
    setCampaignId(undefined);
    setGroupId(undefined);
    setInstanceId(undefined);
    setRange(null);
    reset();
  };
  const today = dayjs().startOf('day');

  return (
    <>
      <PageHeader title="Histórico" subtitle="Cada publicação das suas campanhas, com o grupo, o número usado e o resultado." />
      <Flex wrap gap={12} style={{ marginBottom: 12 }}>
        <Input.Search placeholder="Buscar oferta" allowClear value={searchInput} style={{ width: 220 }} aria-label="Buscar oferta"
          onChange={(e) => { setSearchInput(e.target.value); reset(); }} />
        <DatePicker.RangePicker format="DD/MM/YYYY" value={range} style={{ width: 250 }} placeholder={['De', 'Até']}
          aria-label="Período" onChange={(v) => { setRange(v); reset(); }}
          presets={[
            { label: 'Hoje', value: [today, today] },
            { label: 'Ontem', value: [today.subtract(1, 'day'), today.subtract(1, 'day')] },
            { label: 'Últimos 7 dias', value: [today.subtract(6, 'day'), today] },
            { label: 'Últimos 30 dias', value: [today.subtract(29, 'day'), today] },
          ]} />
        <Select allowClear showSearch optionFilterProp="label" placeholder="Campanha" style={{ width: 180 }} value={campaignId}
          aria-label="Filtrar por campanha" onChange={(v) => { setCampaignId(v); reset(); }}
          options={campaigns.data?.items.map((c) => ({ value: c.id, label: c.name }))} />
        <Select allowClear showSearch filterOption={false} onSearch={setGroupSearch} placeholder="Grupo" style={{ width: 180 }}
          value={groupId} aria-label="Filtrar por grupo" onChange={(v) => { setGroupId(v); setGroupSearch(''); reset(); }}
          options={groups.data?.items.map((g) => ({ value: g.id, label: g.name }))} />
        <Select allowClear placeholder="Número" style={{ width: 140 }} value={instanceId} aria-label="Filtrar por número"
          onChange={(v) => { setInstanceId(v); reset(); }}
          options={instances.data?.map((i) => ({ value: i.id, label: i.name }))} />
        {filtered && <Button type="link" onClick={clear}>Limpar filtros</Button>}
      </Flex>
      <div style={{ marginBottom: 16, overflowX: 'auto' }}>
        <Segmented value={status ?? 'ALL'} aria-label="Situação"
          onChange={(v) => { setStatus(v === 'ALL' ? undefined : (v as PublicationStatus)); reset(); }}
          options={[
            { value: 'ALL', label: withCount('Todas', counts && Object.values(counts).reduce((a, b) => a + b, 0)) },
            ...STATUS_TABS.map((t) => ({ value: t.value, label: withCount(t.label, counts?.[t.value]) })),
          ]} />
      </div>
      {publications.isError
        ? <Result status="error" title="Não foi possível carregar o histórico" subTitle={errorMessage(publications.error)} />
        : <PublicationsTable data={publications.data} loading={publications.isPending || publications.isPlaceholderData}
          page={page} size={size} showCampaign onPage={(p, s) => { setPage(p); setSize(s); }}
          emptyText={status || filtered ? 'Nenhuma publicação com esses filtros'
            : 'Nenhuma publicação ainda. Elas aparecem aqui assim que uma campanha começa.'} />}
    </>
  );
}
