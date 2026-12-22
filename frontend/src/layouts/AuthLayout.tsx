import { Card, Flex, Typography } from 'antd';
import { Navigate, Outlet } from 'react-router-dom';
import { brand } from '@/app/theme';
import { Logo } from '@/shared/components/Logo';
import { useAuthStore } from '@/features/auth/authStore';

/** Layout das telas públicas (entrar, cadastro, recuperação). Usuário logado vai direto ao painel. */
export function AuthLayout() {
  const status = useAuthStore((s) => s.status);
  if (status === 'authenticated') return <Navigate to="/" replace />;

  return (
    <Flex
      vertical
      align="center"
      justify="center"
      style={{ minHeight: '100vh', padding: '32px 16px', background: brand.background }}
    >
      <div style={{ marginBottom: 24 }}>
        <Logo vertical />
      </div>
      <Card style={{ width: '100%', maxWidth: 420 }} styles={{ body: { padding: 32 } }}>
        <Outlet />
      </Card>
      <Typography.Text type="secondary" style={{ marginTop: 24, fontSize: 12 }}>
        Suas ofertas, em todos os grupos, na hora certa.
      </Typography.Text>
    </Flex>
  );
}
