import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { http } from '@/shared/api/http';
import type { Role } from '@/features/auth/api/types';

export type UserStatus = 'ACTIVE' | 'DISABLED';

export interface CompanyUser {
  id: string;
  name: string;
  email: string;
  role: Role;
  status: UserStatus;
  lastLoginAt?: string;
  createdAt: string;
}

export const usersKeys = { all: ['users'] as const };

export const usersApi = {
  list: () => http.get<CompanyUser[]>('/users').then((r) => r.data),
  create: (body: { name: string; email: string; password: string; role: Role }) =>
    http.post<CompanyUser>('/users', body).then((r) => r.data),
  update: (id: string, body: { name: string; role: Role; status: UserStatus }) =>
    http.put<CompanyUser>(`/users/${id}`, body).then((r) => r.data),
  remove: (id: string) => http.delete<void>(`/users/${id}`),
};

export function useCompanyUsers() {
  return useQuery({ queryKey: usersKeys.all, queryFn: usersApi.list });
}

export function useUsersMutation<TVars, TResult>(fn: (vars: TVars) => Promise<TResult>) {
  const client = useQueryClient();
  return useMutation({ mutationFn: fn, onSettled: () => client.invalidateQueries({ queryKey: usersKeys.all }) });
}
