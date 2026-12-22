import type { ReactNode } from 'react';
import { Flex, Typography } from 'antd';
import { brand } from '@/app/theme';

interface StatTileProps {
  icon: ReactNode;
  label: string;
  /** Ausente enquanto carrega ou quando não foi possível carregar. */
  value?: number | string;
  note?: string;
  /** Fundo branco, para usar direto sobre a página. */
  raised?: boolean;
}

export function StatTile({ icon, label, value, note, raised }: StatTileProps) {
  return (
    <div style={{ height: '100%', boxSizing: 'border-box', background: raised ? brand.white : brand.background,
      border: `1px solid ${brand.border}`, borderRadius: 10, padding: 16 }}>
      <Flex gap={8} align="center" style={{ color: brand.primary }}>
        {icon}<Typography.Text type="secondary" style={{ fontSize: 13 }}>{label}</Typography.Text>
      </Flex>
      <div style={{ fontFamily: brand.fontTitle, fontSize: 28, fontWeight: 600, lineHeight: 1.3, marginTop: 4 }}>
        {typeof value === 'number' ? value.toLocaleString('pt-BR') : value ?? '—'}
      </div>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>{note ?? '\u00A0'}</Typography.Text>
    </div>
  );
}
