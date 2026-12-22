/* global chrome */
// Cliente da API do Grupromo. O login (e-mail e senha) gera um token da extensão, guardado só no
// armazenamento local da extensão; a senha nunca é guardada. Cada chamada usa um access token curto,
// renovado automaticamente a partir desse token.
import { DEFAULT_SERVER, problemMessage, serverOrigin } from './core.js';

const LOCAL_KEYS = ['server', 'extensionToken', 'user', 'serverMigrated'];
let access = null; // { token, expiresAt }

export class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export async function getConnection() {
  const saved = await chrome.storage.local.get(LOCAL_KEYS);
  // Em 19/12/2026 o Grupromo saiu do computador do cliente para o endereço público, com as mesmas contas e sessões.
  // Troca uma única vez: quem conectar de novo ao localhost (testes) fica nele.
  if (!saved.serverMigrated) {
    if (saved.server === 'http://localhost:8080') saved.server = DEFAULT_SERVER;
    await chrome.storage.local.set({ serverMigrated: true, ...(saved.server && { server: saved.server }) });
  }
  return { server: saved.server || DEFAULT_SERVER, token: saved.extensionToken || null, user: saved.user || null };
}

/** Permissão de acesso ao servidor: o de produção e o localhost já vêm no manifesto; outros endereços são pedidos ao conectar. */
async function ensurePermission(origin) {
  if (origin.startsWith('http://')) return;
  const origins = [`${origin}/*`];
  if (await chrome.permissions.contains({ origins })) return;
  if (!(await chrome.permissions.request({ origins }))) {
    throw new Error('Permita o acesso da extensão ao endereço do Grupromo para conectar.');
  }
}

async function call(origin, path, { method = 'GET', body, bearer, form, timeout = 30000 } = {}) {
  const headers = {};
  if (bearer) headers.Authorization = `Bearer ${bearer}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  let response;
  try {
    response = await fetch(`${origin}${path}`, {
      method,
      headers,
      body: form ?? (body !== undefined ? JSON.stringify(body) : undefined),
      credentials: 'omit',
      redirect: 'error',
      signal: AbortSignal.timeout(timeout),
    });
  } catch (error) {
    throw new ApiError(error.name === 'TimeoutError'
      ? 'O Grupromo demorou para responder. Tente novamente.'
      : `Não foi possível acessar o Grupromo em ${origin}. Confira o endereço e se o sistema está no ar.`, 0, 'network');
  }
  if (response.status === 204) return null;
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new ApiError(problemMessage(data, response.status), response.status, data?.code);
  return data;
}

function deviceName() {
  const ua = navigator.userAgent;
  const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : 'Chrome';
  const os = /Windows/.test(ua) ? 'Windows' : /Mac OS/.test(ua) ? 'macOS' : /Android/.test(ua) ? 'Android' : /Linux/.test(ua) ? 'Linux' : 'computador';
  return `${browser} · ${os}`;
}

export async function login(serverRaw, email, password) {
  const origin = serverOrigin(serverRaw);
  await ensurePermission(origin);
  const data = await call(origin, '/api/v1/extension/login', {
    method: 'POST', body: { email, password, device: deviceName() },
  });
  access = null;
  await chrome.storage.local.set({ server: origin, serverMigrated: true, extensionToken: data.token, user: data.user });
  return data.user;
}

export async function logout() {
  const { server, token } = await getConnection();
  access = null;
  await chrome.storage.local.remove(['extensionToken', 'user']);
  if (token) await call(server, '/api/v1/extension/logout', { method: 'POST', body: { token } }).catch(() => {});
}

async function accessToken(force = false) {
  if (!force && access && access.expiresAt - Date.now() > 60_000) return access.token;
  const { server, token } = await getConnection();
  if (!token) throw new ApiError('Entre com seu e-mail e senha do Grupromo.', 401, 'not-connected');
  try {
    const data = await call(server, '/api/v1/extension/token', { method: 'POST', body: { token } });
    access = { token: data.accessToken, expiresAt: Date.parse(data.expiresAt) };
    await chrome.storage.local.set({ user: data.user });
    return access.token;
  } catch (error) {
    if (error.status === 401 || error.status === 403) {
      access = null;
      await chrome.storage.local.remove(['extensionToken', 'user']);
      throw new ApiError(error.message, 401, 'not-connected');
    }
    throw error;
  }
}

/** Chamada autenticada; renova o access token e repete uma vez se ele expirar no caminho. */
export async function api(path, options = {}) {
  const { server } = await getConnection();
  try {
    return await call(server, path, { ...options, bearer: await accessToken() });
  } catch (error) {
    if (error.status !== 401 || error.code === 'not-connected') throw error;
    return call(server, path, { ...options, bearer: await accessToken(true) });
  }
}

export async function uploadImage(blob) {
  const form = new FormData();
  form.append('file', blob, 'produto.jpg');
  return api('/api/v1/media', { method: 'POST', form, timeout: 60000 });
}

export async function panelUrl(path) {
  const { server } = await getConnection();
  return `${server}${path}`;
}
