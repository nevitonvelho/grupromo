import { useEffect, type ReactNode } from 'react';
import { Flex, Spin } from 'antd';
import { Navigate, useLocation } from 'react-router-dom';
import { refreshSession } from '@/shared/api/http';
import { useAuthStore } from '../authStore';
import type { Role } from '../api/types';

/**
 * Restaura a sessão ao abrir o app (o refresh token está em cookie HttpOnly,
 * então a única forma de saber se há sessão é tentar renová-la).
 */
export function SessionBootstrap({ children }: { children: ReactNode }) {
  const status = useAuthStore((s) => s.status);
  const clear = useAuthStore((s) => s.clear);

  useEffect(() => {
    if (status === 'loading') {
      refreshSession().catch(() => clear());
    }
  }, [status, clear]);

  if (status === 'loading') {
    return (
      <Flex align="center" justify="center" style={{ minHeight: '100vh' }}>
        <Spin size="large" />
      </Flex>
    );
  }
  return <>{children}</>;
}

/** Exige usuário autenticado; caso contrário, vai para /entrar preservando o destino. */
export function RequireAuth({ children, roles }: { children: ReactNode; roles?: Role[] }) {
  const { status, user } = useAuthStore();
  const location = useLocation();
  if (status !== 'authenticated' || !user) {
    return <Navigate to="/entrar" replace state={{ from: location.pathname }} />;
  }
  if (roles && !roles.includes(user.role)) {
    return <Navigate to="/" replace />;
  }
  return <>{children}</>;
}
