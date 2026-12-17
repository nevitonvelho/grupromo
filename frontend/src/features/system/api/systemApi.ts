import { useQuery } from '@tanstack/react-query';
import { http } from '@/shared/api/http';

export type ComponentStatus = 'UP' | 'DOWN' | 'UNKNOWN';
export type OverallStatus = 'UP' | 'DEGRADED' | 'DOWN';

export interface SystemStatus {
  application: string;
  version: string;
  status: OverallStatus;
  components: Record<'database' | 'redis' | 'evolution', ComponentStatus>;
  checkedAt: string;
}

export async function fetchSystemStatus(): Promise<SystemStatus> {
  const { data } = await http.get<SystemStatus>('/system/status');
  return data;
}

export const systemKeys = {
  status: ['system', 'status'] as const,
};

export function useSystemStatus() {
  return useQuery({
    queryKey: systemKeys.status,
    queryFn: fetchSystemStatus,
    refetchInterval: 30_000,
  });
}
