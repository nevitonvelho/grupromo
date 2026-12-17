import type { ThemeConfig } from 'antd';

/** Paleta oficial do GRUPIX. */
export const brand = {
  primary: '#16A34A',
  primaryDark: '#14532D',
  accent: '#22C55E',
  background: '#F8FAFC',
  text: '#111827',
  white: '#FFFFFF',
  border: '#E5E7EB',
  muted: '#6B7280',
} as const;

export const theme: ThemeConfig = {
  token: {
    colorPrimary: brand.primary,
    colorSuccess: brand.accent,
    colorLink: brand.primary,
    colorTextBase: brand.text,
    colorBgLayout: brand.background,
    colorBorderSecondary: brand.border,
    borderRadius: 8,
    fontFamily:
      "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
    fontSize: 14,
  },
  components: {
    Layout: {
      siderBg: brand.white,
      headerBg: brand.white,
      bodyBg: brand.background,
      headerHeight: 60,
      headerPadding: '0 24px',
    },
    Menu: {
      itemBg: brand.white,
      itemSelectedBg: '#F0FDF4',
      itemSelectedColor: brand.primaryDark,
      itemBorderRadius: 8,
      itemMarginInline: 8,
    },
    Card: {
      borderRadiusLG: 12,
    },
  },
};
