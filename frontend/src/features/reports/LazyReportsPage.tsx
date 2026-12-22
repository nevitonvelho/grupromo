import { Suspense, lazy } from 'react';
import { Skeleton } from 'antd';

const Page = lazy(() => import('./ReportsPage').then((m) => ({ default: m.ReportsPage })));

/** Carregada sob demanda: só os relatórios usam a biblioteca de gráficos. */
export function LazyReportsPage() {
  return <Suspense fallback={<Skeleton active />}><Page /></Suspense>;
}
