import { useEffect } from 'react';
import { Avatar, Badge, Button, Drawer, Dropdown, Flex, Grid, Layout, Menu, Tooltip, Typography } from 'antd';
import { LogoutOutlined, MenuFoldOutlined, MenuOutlined, MenuUnfoldOutlined, UserOutlined } from '@ant-design/icons';
import { useQueryClient } from '@tanstack/react-query';
import { authApi } from '@/features/auth/api/authApi';
import { useAuthStore } from '@/features/auth/authStore';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { brand } from '@/app/theme';
import { Logo } from '@/shared/components/Logo';
import { NAV_ITEMS, findNavItemByPath } from '@/shared/config/navigation';
import { useUiStore } from '@/store/uiStore';
import { useSystemStatus } from '@/features/system/api/systemApi';

const { Header, Sider, Content } = Layout;

const STATUS_BADGE = {
  UP: { status: 'success', text: 'Operacional' },
  DEGRADED: { status: 'warning', text: 'Instável' },
  DOWN: { status: 'error', text: 'Indisponível' },
} as const;

function PlatformStatusBadge() {
  const { data, isError } = useSystemStatus();
  const badge = isError ? STATUS_BADGE.DOWN : data ? STATUS_BADGE[data.status] : undefined;
  if (!badge) return null;
  return (
    <Tooltip title="Situação da plataforma">
      <Badge status={badge.status} text={<Typography.Text type="secondary">{badge.text}</Typography.Text>} />
    </Tooltip>
  );
}

function UserMenu({ compact }: { compact: boolean }) {
  const user = useAuthStore((s) => s.user);
  const clear = useAuthStore((s) => s.clear);
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  if (!user) return null;

  const logout = async () => {
    try {
      await authApi.logout();
    } finally {
      clear();
      queryClient.clear();
      navigate('/entrar', { replace: true });
    }
  };

  const initials = user.name.split(/\s+/).slice(0, 2).map((p) => p[0]?.toUpperCase()).join('');
  return (
    <Dropdown
      trigger={['click']}
      placement="bottomRight"
      menu={{
        items: [
          {
            key: 'who', disabled: true,
            label: (
              <div style={{ minWidth: 200 }}>
                <Typography.Text strong style={{ display: 'block' }}>{user.name}</Typography.Text>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>{user.email}</Typography.Text>
                {user.tenant && (
                  <Typography.Text type="secondary" style={{ fontSize: 12, display: 'block' }}>{user.tenant.name}</Typography.Text>
                )}
              </div>
            ),
          },
          { type: 'divider' },
          { key: 'profile', icon: <UserOutlined />, label: 'Meu perfil', onClick: () => navigate('/configuracoes') },
          { key: 'logout', icon: <LogoutOutlined />, label: 'Sair', onClick: () => void logout() },
        ],
      }}
    >
      <Button type="text" style={{ height: 40, paddingInline: 8 }} aria-label="Menu do usuário">
        <Flex align="center" gap={8}>
          <Avatar size={28} style={{ background: brand.primary }}>{initials}</Avatar>
          {!compact && <Typography.Text style={{ maxWidth: 160 }} ellipsis>{user.name}</Typography.Text>}
        </Flex>
      </Button>
    </Dropdown>
  );
}

export function AppLayout() {
  const screens = Grid.useBreakpoint();
  const isMobile = !screens.lg;
  const location = useLocation();
  const navigate = useNavigate();
  const { sidebarCollapsed, toggleSidebar, mobileNavOpen, setMobileNavOpen } = useUiStore();

  const current = findNavItemByPath(location.pathname);
  useEffect(() => {
    document.title = current ? `Grupromo · ${current.label}` : 'Grupromo';
    return () => { document.title = 'Grupromo'; };
  }, [current]);
  const menu = (
    <Menu
      mode="inline"
      selectedKeys={current ? [current.key] : []}
      items={NAV_ITEMS.map((item) => ({ key: item.key, icon: item.icon, label: item.label }))}
      onClick={({ key }) => {
        const target = NAV_ITEMS.find((i) => i.key === key);
        if (target) navigate(target.path);
        setMobileNavOpen(false);
      }}
      style={{ borderInlineEnd: 'none', paddingTop: 8 }}
    />
  );

  return (
    <Layout style={{ minHeight: '100vh' }}>
      {!isMobile && (
        <Sider
          width={240}
          collapsed={sidebarCollapsed}
          collapsedWidth={72}
          style={{ borderInlineEnd: `1px solid ${brand.border}`, position: 'sticky', top: 0, height: '100vh' }}
        >
          <div style={{ height: 60, display: 'flex', alignItems: 'center', paddingInline: 22 }}>
            <Logo compact={sidebarCollapsed} />
          </div>
          {menu}
        </Sider>
      )}

      <Drawer
        open={isMobile && mobileNavOpen}
        onClose={() => setMobileNavOpen(false)}
        placement="left"
        size={260}
        title={<Logo />}
        styles={{ body: { padding: 0 } }}
      >
        {menu}
      </Drawer>

      <Layout>
        <Header
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 12,
            borderBottom: `1px solid ${brand.border}`,
            position: 'sticky',
            top: 0,
            zIndex: 10,
            paddingInline: isMobile ? 16 : 24,
          }}
        >
          {isMobile ? (
            <>
              <Button type="text" icon={<MenuOutlined />} onClick={() => setMobileNavOpen(true)} aria-label="Abrir menu" />
              <Logo />
            </>
          ) : (
            <Button
              type="text"
              icon={sidebarCollapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
              onClick={toggleSidebar}
              aria-label={sidebarCollapsed ? 'Expandir menu' : 'Recolher menu'}
            />
          )}
          <div style={{ flex: 1 }} />
          {!isMobile && <PlatformStatusBadge />}
          <UserMenu compact={isMobile} />
        </Header>

        <Content style={{ padding: isMobile ? 16 : 32, maxWidth: 1280, width: '100%', margin: '0 auto' }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
