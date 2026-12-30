import type { ReactNode } from 'react';
import {
  AppstoreOutlined,
  BarChartOutlined,
  CalendarOutlined,
  CreditCardOutlined,
  HistoryOutlined,
  LinkOutlined,
  NotificationOutlined,
  SettingOutlined,
  ShoppingOutlined,
  TagOutlined,
  TeamOutlined,
  WhatsAppOutlined,
} from '@ant-design/icons';

export interface NavItem {
  key: string;
  path: string;
  label: string;
  icon: ReactNode;
  /** Etapa do roadmap em que o módulo é entregue. */
  stage: number;
  /** Resumo exibido enquanto o módulo não estiver disponível. */
  summary: string;
}

/** Fonte única da navegação: alimenta sidebar, rotas e páginas pendentes. */
export const NAV_ITEMS: NavItem[] = [
  { key: 'overview', path: '/', label: 'Visão geral', icon: <AppstoreOutlined />, stage: 1,
    summary: 'Indicadores da sua conta e situação da plataforma.' },
  { key: 'whatsapp', path: '/whatsapp', label: 'WhatsApp', icon: <WhatsAppOutlined />, stage: 3,
    summary: 'Conecte seus números pelo QR Code e acompanhe o status de cada conexão.' },
  { key: 'groups', path: '/grupos', label: 'Grupos', icon: <TeamOutlined />, stage: 4,
    summary: 'Sincronize, organize e autorize os grupos que receberão suas publicações.' },
  { key: 'links', path: '/links', label: 'Links de grupos', icon: <LinkOutlined />, stage: 5,
    summary: 'Link fixo para landing pages que cria grupos novos quando o atual enche.' },
  { key: 'offers', path: '/ofertas', label: 'Ofertas', icon: <ShoppingOutlined />, stage: 4,
    summary: 'Cadastre ofertas com preço, imagem e link, e personalize modelos de mensagem.' },
  { key: 'coupons', path: '/cupons', label: 'Cupons', icon: <TagOutlined />, stage: 5,
    summary: 'Cadastre cupons das lojas, com validade, e use nas campanhas.' },
  { key: 'campaigns', path: '/campanhas', label: 'Campanhas', icon: <NotificationOutlined />, stage: 5,
    summary: 'Combine ofertas, grupos e números em campanhas com frequência e intervalos.' },
  { key: 'schedules', path: '/agendamentos', label: 'Agendamentos', icon: <CalendarOutlined />, stage: 5,
    summary: 'Veja, pause, retome ou cancele publicações agendadas e recorrentes.' },
  { key: 'history', path: '/historico', label: 'Histórico', icon: <HistoryOutlined />, stage: 5,
    summary: 'Consulte cada publicação enviada, com grupo, número utilizado e resultado.' },
  { key: 'reports', path: '/relatorios', label: 'Relatórios', icon: <BarChartOutlined />, stage: 6,
    summary: 'Gráficos por período, número, grupo, campanha e status.' },
  { key: 'subscription', path: '/assinatura', label: 'Assinatura', icon: <CreditCardOutlined />, stage: 6,
    summary: 'Seu plano, limites de uso, faturas e situação do pagamento.' },
  { key: 'settings', path: '/configuracoes', label: 'Configurações', icon: <SettingOutlined />, stage: 2,
    summary: 'Perfil, senha, usuários da empresa e permissões.' },
];

export function findNavItemByPath(pathname: string): NavItem | undefined {
  if (pathname === '/') return NAV_ITEMS[0];
  return NAV_ITEMS.find((item) => item.path !== '/' && pathname.startsWith(item.path));
}
