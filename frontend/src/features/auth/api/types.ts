export type Role = 'SUPER_ADMIN' | 'TENANT_ADMIN' | 'TENANT_USER';

export interface Me {
  id: string;
  name: string;
  email: string;
  role: Role;
  tenant: { id: string; name: string } | null;
}

export interface SessionResponse {
  accessToken: string;
  expiresAt: string;
  user: Me;
}

export const ROLE_LABELS: Record<Role, string> = {
  SUPER_ADMIN: 'Administrador da plataforma',
  TENANT_ADMIN: 'Administrador',
  TENANT_USER: 'Operador',
};
