import axios, { AxiosError, type AxiosAdapter } from 'axios';
import { http } from './http';
import { useAuthStore } from '@/features/auth/authStore';

const session = (token: string) => ({
  accessToken: token,
  expiresAt: '2030-01-01T00:00:00Z',
  user: { id: 'u1', name: 'Ana', email: 'ana@x.com', role: 'TENANT_ADMIN' as const, tenant: { id: 't1', name: 'Loja' } },
});

describe('http — renovação de sessão', () => {
  const originalAdapter = http.defaults.adapter;
  afterEach(() => {
    http.defaults.adapter = originalAdapter;
    vi.restoreAllMocks();
    useAuthStore.setState({ status: 'loading', accessToken: null, user: null });
  });

  it('renova o token após 401 e repete a requisição com o token novo', async () => {
    useAuthStore.getState().setSession(session('velho'));
    const seen: string[] = [];
    const adapter: AxiosAdapter = async (config) => {
      const auth = String(config.headers.Authorization);
      seen.push(auth);
      if (auth === 'Bearer velho') {
        throw new AxiosError('401', '401', config, null, { status: 401, data: {}, statusText: '', headers: {}, config });
      }
      return { status: 200, data: { ok: true }, statusText: 'OK', headers: {}, config };
    };
    http.defaults.adapter = adapter;
    vi.spyOn(axios, 'post').mockResolvedValue({ data: session('novo') });

    const res = await http.get('/me');

    expect(res.data).toEqual({ ok: true });
    expect(seen).toEqual(['Bearer velho', 'Bearer novo']);
    expect(useAuthStore.getState().accessToken).toBe('novo');
  });

  it('encerra a sessão local quando a renovação falha', async () => {
    useAuthStore.getState().setSession(session('velho'));
    http.defaults.adapter = async (config) => {
      throw new AxiosError('401', '401', config, null, { status: 401, data: {}, statusText: '', headers: {}, config });
    };
    vi.spyOn(axios, 'post').mockRejectedValue(new Error('sem sessão'));

    await expect(http.get('/me')).rejects.toBeInstanceOf(AxiosError);
    expect(useAuthStore.getState().status).toBe('anonymous');
  });
});
