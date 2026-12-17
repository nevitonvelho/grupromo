import { brand } from '@/app/theme';

export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 10 }} aria-label="GRUPIX">
      <svg width="28" height="28" viewBox="0 0 32 32" aria-hidden="true">
        <rect width="32" height="32" rx="8" fill={brand.primary} />
        <path
          d="M21.5 11.2A7 7 0 1 0 23 16h-6.5"
          fill="none"
          stroke="#fff"
          strokeWidth="3"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <circle cx="23" cy="9" r="2" fill={brand.accent} stroke="#fff" strokeWidth="1" />
      </svg>
      {!compact && (
        <span style={{ fontWeight: 700, fontSize: 18, letterSpacing: 0.5, color: brand.primaryDark }}>
          GRUPIX
        </span>
      )}
    </span>
  );
}
