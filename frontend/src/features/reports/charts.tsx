import { Flex, Typography } from 'antd';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { ReportBucket, ReportCounts } from './reportsApi';

/** De baixo para cima na coluna. Azul e vermelho-escuro distinguíveis por daltônicos; cinza para canceladas. */
const SERIES: { key: keyof ReportCounts; label: string; color: string }[] = [
  { key: 'sent', label: 'Enviadas', color: '#2563EB' },
  { key: 'cancelled', label: 'Canceladas', color: '#94A3B8' },
  { key: 'failed', label: 'Falharam', color: '#B91C1C' },
];

const AXIS = { tickLine: false, tick: { fill: '#6B7280', fontSize: 12 } } as const;
const number = (n: number) => n.toLocaleString('pt-BR');

interface ShapeProps {
  x?: number;
  y?: number;
  width?: number;
  height?: number;
  payload?: ReportCounts;
}

/** Segmento com 2px de respiro acima; só o do topo tem os cantos arredondados. */
function segment(color: string, above: (keyof ReportCounts)[]) {
  return function Segment({ x = 0, y = 0, width = 0, height = 0, payload }: ShapeProps) {
    if (height <= 0 || width <= 0) return null;
    const top = !above.some((k) => (payload?.[k] ?? 0) > 0);
    const gap = top ? 0 : Math.min(2, height / 2);
    const r = top ? Math.min(4, width / 2, height) : 0;
    const y0 = y + gap;
    const bottom = y + height;
    return <path fill={color} d={`M${x},${bottom}V${y0 + r}Q${x},${y0} ${x + r},${y0}H${x + width - r}Q${x + width},${y0} ${x + width},${y0 + r}V${bottom}Z`} />;
  };
}

const SHAPES = SERIES.map((s, i) => segment(s.color, SERIES.slice(i + 1).map((o) => o.key)));
const HOUR_SHAPE = segment(SERIES[0]!.color, []);

function TooltipBox({ title, rows }: { title: string; rows: { label: string; color: string; value: number }[] }) {
  return (
    <div style={{ background: '#FFFFFF', border: '1px solid #E5E7EB', borderRadius: 8, padding: '8px 12px',
      boxShadow: '0 4px 12px rgba(17, 24, 39, 0.08)' }}>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>{title}</Typography.Text>
      {rows.map((r) => (
        <Flex key={r.label} align="center" gap={8}>
          <span style={{ width: 12, height: 3, borderRadius: 2, background: r.color }} />
          <Typography.Text strong>{number(r.value)}</Typography.Text>
          <Typography.Text type="secondary">{r.label}</Typography.Text>
        </Flex>
      ))}
    </div>
  );
}

export function Legend() {
  return (
    <Flex gap={16} wrap>
      {SERIES.map((s) => (
        <Flex key={s.key} align="center" gap={6}>
          <span style={{ width: 10, height: 10, borderRadius: 2, background: s.color }} />
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{s.label}</Typography.Text>
        </Flex>
      ))}
    </Flex>
  );
}

export function PeriodChart({ data, height = 280 }: { data: ReportBucket[]; height?: number }) {
  return (
    <ResponsiveContainer width="100%" height={height}>
      <BarChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
        <CartesianGrid vertical={false} stroke="#E5E7EB" />
        <XAxis dataKey="label" {...AXIS} axisLine={{ stroke: '#D1D5DB' }} minTickGap={16} />
        <YAxis {...AXIS} axisLine={false} allowDecimals={false} width={44} tickFormatter={number} />
        <Tooltip cursor={{ fill: 'rgba(17, 24, 39, 0.04)' }} isAnimationActive={false}
          content={({ active, payload }) => {
            const b = payload?.[0]?.payload as ReportBucket | undefined;
            return active && b
              ? <TooltipBox title={b.title} rows={SERIES.map((s) => ({ label: s.label, color: s.color, value: b[s.key] }))} />
              : null;
          }} />
        {SERIES.map((s, i) => (
          <Bar key={s.key} dataKey={s.key} stackId="status" maxBarSize={24} shape={SHAPES[i]} isAnimationActive={false} />
        ))}
      </BarChart>
    </ResponsiveContainer>
  );
}

export function HourChart({ data }: { data: { hour: number; sent: number }[] }) {
  return (
    <ResponsiveContainer width="100%" height={240}>
      <BarChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
        <CartesianGrid vertical={false} stroke="#E5E7EB" />
        <XAxis dataKey="hour" {...AXIS} axisLine={{ stroke: '#D1D5DB' }} interval={2} tickFormatter={(h: number) => `${h}h`} />
        <YAxis {...AXIS} axisLine={false} allowDecimals={false} width={44} tickFormatter={number} />
        <Tooltip cursor={{ fill: 'rgba(17, 24, 39, 0.04)' }} isAnimationActive={false}
          content={({ active, payload }) => {
            const h = payload?.[0]?.payload as { hour: number; sent: number } | undefined;
            return active && h
              ? <TooltipBox title={`Das ${h.hour}h às ${(h.hour + 1) % 24}h`} rows={[{ label: 'Enviadas', color: SERIES[0]!.color, value: h.sent }]} />
              : null;
          }} />
        <Bar dataKey="sent" maxBarSize={24} shape={HOUR_SHAPE} isAnimationActive={false} />
      </BarChart>
    </ResponsiveContainer>
  );
}
