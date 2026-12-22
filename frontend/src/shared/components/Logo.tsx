import { brand } from '@/app/theme';

/** Símbolo oficial (G-balão), na malha 64×64 do manual da marca. Não redesenhar nem mudar as proporções. */
export function BrandSymbol({ size = 28 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 64 64" fill="none" aria-hidden="true" style={{ flexShrink: 0 }}>
      <path
        d="M38 12H26A14 14 0 0 0 12 26V52H38A14 14 0 0 0 52 38V32H36"
        stroke={brand.primary}
        strokeWidth="10"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <rect x="47" y="7" width="10" height="10" rx="3" fill={brand.accent} />
    </svg>
  );
}

/** Logotipo: horizontal (padrão), vertical centralizado ou só o símbolo ({@code compact}). */
export function Logo({ compact = false, vertical = false }: { compact?: boolean; vertical?: boolean }) {
  return (
    <span role="img" aria-label="GRUPROMO" style={{ display: 'inline-flex', alignItems: 'center',
      flexDirection: vertical ? 'column' : 'row', gap: vertical ? 8 : 7 }}>
      <BrandSymbol size={vertical ? 60 : 28} />
      {!compact && (
        <span style={{ fontFamily: brand.fontTitle, fontWeight: 700, fontSize: vertical ? 24 : 21, lineHeight: 1,
          letterSpacing: '-0.02em', color: brand.text }}>
          GRUPROMO
        </span>
      )}
    </span>
  );
}
