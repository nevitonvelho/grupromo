import type { InstanceStatus } from '../api/whatsappApi';

export const STATUS_META: Record<InstanceStatus, { color: string; label: string }> = {
  PENDING: { color: 'default', label: 'Aguardando conexão' },
  CONNECTING: { color: 'processing', label: 'Conectando' },
  CONNECTED: { color: 'success', label: 'Conectado' },
  DISCONNECTED: { color: 'warning', label: 'Desconectado' },
  RESTRICTED: { color: 'error', label: 'Restrito pelo WhatsApp' },
};
