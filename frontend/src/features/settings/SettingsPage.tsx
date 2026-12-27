import { Card, Tabs } from 'antd';
import { useSearchParams } from 'react-router-dom';
import { PageHeader } from '@/shared/components/PageHeader';
import { useAuthStore } from '@/features/auth/authStore';
import { StoresTab } from '@/features/stores/components/StoresTab';
import { ImagesTab } from './components/ImagesTab';
import { ProfileTab } from './components/ProfileTab';
import { ExtensionTab } from './components/ExtensionTab';
import { SecurityTab } from './components/SecurityTab';
import { UsersTab } from './components/UsersTab';

export function SettingsPage() {
  const role = useAuthStore((s) => s.user?.role);
  const [params, setParams] = useSearchParams();
  const items = [
    { key: 'perfil', label: 'Perfil', children: <ProfileTab /> },
    { key: 'seguranca', label: 'Segurança', children: <SecurityTab /> },
    ...(role === 'TENANT_ADMIN' || role === 'TENANT_USER' ? [{ key: 'imagens', label: 'Imagens', children: <ImagesTab /> }] : []),
    ...(role === 'TENANT_ADMIN' || role === 'TENANT_USER' ? [{ key: 'lojas', label: 'Lojas', children: <StoresTab /> }] : []),
    { key: 'extensao', label: 'Extensão do navegador', children: <ExtensionTab /> },
    ...(role === 'TENANT_ADMIN' ? [{ key: 'usuarios', label: 'Usuários', children: <UsersTab /> }] : []),
  ];
  const active = items.some((i) => i.key === params.get('aba')) ? params.get('aba')! : 'perfil';

  return (
    <>
      <PageHeader title="Configurações" subtitle="Seu perfil, sua senha, o formato das imagens, as lojas conectadas, a extensão do navegador e os usuários da empresa." />
      <Card>
        <Tabs activeKey={active} onChange={(key) => setParams({ aba: key }, { replace: true })} items={items} />
      </Card>
    </>
  );
}
