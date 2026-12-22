import type { ThemeConfig } from 'antd';

/**
 * Identidade visual do Grupromo. Azul Grupromo: símbolo e destaques; azul escuro: botões e texto azul;
 * azul destaque: o pixel e ações em fundo escuro. Sora nos títulos, Inter na interface.
 * Verde só indica estado (enviada, conectado).
 */
export const brand = {
  primary: '#2563EB',
  primaryDark: '#1E3A8A',
  accent: '#60A5FA',
  background: '#F8FAFC',
  text: '#111827',
  success: '#16A34A',
  white: '#FFFFFF',
  border: '#E5E7EB',
  muted: '#6B7280',
  fontTitle: "'Sora Variable', 'Inter Variable', system-ui, sans-serif",
} as const;

export const theme: ThemeConfig = {
  token: {
    colorPrimary: brand.primary,
    blue: brand.primary,
    green: brand.success,
    colorInfo: brand.primary,
    colorSuccess: brand.success,
    colorLink: brand.primaryDark,
    colorLinkHover: brand.primary,
    colorLinkActive: brand.primaryDark,
    colorTextBase: brand.text,
    colorBgLayout: brand.background,
    colorBorderSecondary: brand.border,
    borderRadius: 8,
    fontFamily:
      "'Inter Variable', Inter, system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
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
      itemSelectedBg: '#EFF6FF',
      itemSelectedColor: brand.primaryDark,
      itemBorderRadius: 8,
      itemMarginInline: 8,
    },
    Button: {
      colorPrimary: brand.primaryDark,
      colorPrimaryHover: '#1E40AF',
      colorPrimaryActive: '#172554',
    },
    Card: {
      borderRadiusLG: 12,
    },
  },
};
