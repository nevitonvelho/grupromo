import { useMemo, useState } from 'react';
import { Badge, Calendar, Flex, Popover, Typography } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { upcomingRuns, type CampaignSummary } from './api/campaignsApi';

interface DayEntry {
  campaign: CampaignSummary;
  times: Date[];
}

/** Calendário do mês com as execuções previstas de cada campanha. */
export function SchedulesCalendar({ campaigns, onOpen }: { campaigns: CampaignSummary[]; onOpen: (id: string) => void }) {
  const [month, setMonth] = useState<Dayjs>(dayjs());

  const byDay = useMemo(() => {
    const from = month.startOf('month').subtract(7, 'day').toDate();
    const to = month.endOf('month').add(7, 'day').toDate();
    const map = new Map<string, DayEntry[]>();
    for (const c of campaigns) {
      for (const run of upcomingRuns(c, from, to)) {
        const key = dayjs(run).format('YYYY-MM-DD');
        const list = map.get(key) ?? [];
        const entry = list.find((e) => e.campaign.id === c.id);
        if (entry) entry.times.push(run);
        else list.push({ campaign: c, times: [run] });
        map.set(key, list);
      }
    }
    return map;
  }, [campaigns, month]);

  return (
    <Calendar value={month} onPanelChange={setMonth}
      onSelect={(d, { source }) => { if (source !== 'date') setMonth(d); }}
      cellRender={(current, info) => {
        if (info.type !== 'date') return info.originNode;
        const entries = byDay.get(current.format('YYYY-MM-DD'));
        if (!entries) return null;
        return (
          <Flex vertical gap={2}>
            {entries.map(({ campaign, times }) => (
              <Popover key={campaign.id} title={campaign.name} trigger="hover"
                content={
                  <div style={{ maxWidth: 260 }}>
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                      {times.length} execução(ões) neste dia{campaign.status === 'PAUSED' ? ' · campanha pausada' : ''}
                    </Typography.Text>
                    <div style={{ marginTop: 4 }}>
                      {times.slice(0, 12).map((t) => dayjs(t).format('HH:mm')).join(' · ')}
                      {times.length > 12 && ` · +${times.length - 12}`}
                    </div>
                  </div>
                }>
                <div role="button" tabIndex={0} style={{ cursor: 'pointer', overflow: 'hidden', whiteSpace: 'nowrap', textOverflow: 'ellipsis', fontSize: 12 }}
                  onClick={(e) => { e.stopPropagation(); onOpen(campaign.id); }}
                  onKeyDown={(e) => { if (e.key === 'Enter') onOpen(campaign.id); }}>
                  <Badge status={campaign.status === 'PAUSED' ? 'warning' : 'processing'} />
                  {' '}{dayjs(times[0]).format('HH:mm')} {campaign.name}
                  {times.length > 1 && <Typography.Text type="secondary" style={{ fontSize: 12 }}> ({times.length}×)</Typography.Text>}
                </div>
              </Popover>
            ))}
          </Flex>
        );
      }} />
  );
}
