import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { useAuthStore } from '@/features/auth/authStore';
import type { SessionResponse } from '@/features/auth/api/types';

/**
 * Cliente HTTP único da aplicação. Sempre relativo (/api): em produção o nginx
 * encaminha para o backend; em desenvolvimento o proxy do Vite faz o mesmo.
 * Nenhuma credencial de integração (ex.: Evolution API) passa pelo frontend.
 */
export const http = axios.create({
  baseURL: '/api/v1',
  timeout: 20_000,
  headers: { 'Content-Type': 'application/json' },
  withCredentials: true,
});

/** Formato RFC 9457 devolvido pelo backend. */
export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
  errors?: Record<string, string>;
}

/** Extrai uma mensagem segura para exibir ao usuário. */
export function errorMessage(error: unknown, fallback = 'Não foi possível concluir a operação.'): string {
  if (error instanceof AxiosError) {
    const problem = error.response?.data as ProblemDetail | undefined;
    if (problem?.detail) return problem.detail;
    if (!error.response) return 'Sem conexão com o servidor. Verifique sua internet.';
  }
  return fallback;
}

export function problemOf(error: unknown): ProblemDetail | undefined {
  return error instanceof AxiosError ? (error.response?.data as ProblemDetail | undefined) : undefined;
}

// ---------------------------------------------------------------------------
// Sessão: renovação transparente do access token (refresh token em cookie HttpOnly)
// ---------------------------------------------------------------------------

let refreshInFlight: Promise<SessionResponse> | null = null;

async function doRefresh(): Promise<SessionResponse> {
  try {
    const { data } = await axios.post<SessionResponse>('/api/v1/auth/refresh', null, { withCredentials: true });
    return data;
  } catch (error) {
    // Outra aba pode ter acabado de rotacionar o cookie: tenta uma vez mais com o cookie novo.
    if (error instanceof AxiosError && error.response?.status === 401) {
      await new Promise((r) => setTimeout(r, 400));
      const { data } = await axios.post<SessionResponse>('/api/v1/auth/refresh', null, { withCredentials: true });
      return data;
    }
    throw error;
  }
}

/** Renova a sessão. Chamadas simultâneas compartilham a mesma requisição. */
export function refreshSession(): Promise<SessionResponse> {
  if (!refreshInFlight) {
    refreshInFlight = doRefresh()
      .then((session) => {
        useAuthStore.getState().setSession(session);
        return session;
      })
      .finally(() => {
        refreshInFlight = null;
      });
  }
  return refreshInFlight;
}

http.interceptors.request.use((config) => {
  const token = useAuthStore.getState().accessToken;
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

http.interceptors.response.use(undefined, async (error: AxiosError) => {
  const original = error.config as (InternalAxiosRequestConfig & { _retried?: boolean }) | undefined;
  // Rotas públicas de autenticação não disparam renovação de sessão.
  const isAuthCall = /^\/auth\/(login|register|refresh|logout|forgot-password|reset-password)$/.test(original?.url ?? '');
  if (error.response?.status === 401 && original && !original._retried && !isAuthCall) {
    original._retried = true;
    try {
      const session = await refreshSession();
      original.headers.Authorization = `Bearer ${session.accessToken}`;
      return http(original);
    } catch {
      useAuthStore.getState().clear();
    }
  }
  return Promise.reject(error);
});
