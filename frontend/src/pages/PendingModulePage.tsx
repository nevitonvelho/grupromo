import { PageHeader } from '@/shared/components/PageHeader';
import { ModulePending } from '@/shared/components/ModulePending';
import type { NavItem } from '@/shared/config/navigation';

export function PendingModulePage({ item }: { item: NavItem }) {
  return (
    <>
      <PageHeader title={item.label} />
      <ModulePending item={item} />
    </>
  );
}
