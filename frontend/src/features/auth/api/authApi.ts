import { http } from '@/shared/api/http';
import type { Me, SessionResponse } from './types';

export const authApi = {
  login: (body: { email: string; password: string }) =>
    http.post<SessionResponse>('/auth/login', body).then((r) => r.data),
  register: (body: { companyName: string; name: string; email: string; password: string }) =>
    http.post<SessionResponse>('/auth/register', body).then((r) => r.data),
  logout: () => http.post<void>('/auth/logout'),
  forgotPassword: (email: string) => http.post<void>('/auth/forgot-password', { email }),
  resetPassword: (token: string, newPassword: string) =>
    http.post<void>('/auth/reset-password', { token, newPassword }),
  changePassword: (currentPassword: string, newPassword: string) =>
    http.put<void>('/auth/password', { currentPassword, newPassword }),
  me: () => http.get<Me>('/me').then((r) => r.data),
  updateProfile: (name: string) => http.put<Me>('/me', { name }).then((r) => r.data),
};
