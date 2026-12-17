import type { GroupAvailability } from '../api/groupsApi';

export const AVAILABILITY_META: Record<GroupAvailability, { color: string; label: string; hint: string }> = {
  AVAILABLE: {
    color: 'success',
    label: 'Pode publicar',
    hint: 'Pelo menos um dos seus números participa deste grupo e pode enviar mensagens nele.',
  },
  ADMINS_ONLY: {
    color: 'warning',
    label: 'Só administradores',
    hint: 'Neste grupo só administradores enviam mensagens, e nenhum dos seus números é administrador.',
  },
  UNAVAILABLE: {
    color: 'default',
    label: 'Sem número',
    hint: 'Nenhum dos seus números participa mais deste grupo.',
  },
};
