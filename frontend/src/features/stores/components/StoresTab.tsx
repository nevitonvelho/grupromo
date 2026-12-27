import { useState } from 'react';
import { Alert, App, Button, Card, Flex, Popconfirm, Skeleton, Space, Tag, Typography } from 'antd';
import { useAuthStore } from '@/features/auth/authStore';
import { errorMessage } from '@/shared/api/http';
import { storesApi, useStoreMutation, useStores, type StoreIntegration } from '../api/storesApi';
import { StoreConnectModal } from './StoreConnectModal';

const dateTime = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' });

/** Configurações → Lojas: cada empresa conecta as próprias contas de afiliado. */
export function StoresTab() {
  const admin = useAuthStore((s) => s.user?.role === 'TENANT_ADMIN');
  const stores = useStores();
  const [editing, setEditing] = useState<StoreIntegration>();

  return (
    <div style={{ maxWidth: 720 }}>
      <Typography.Paragraph type="secondary">
        Conecte a sua conta de afiliado para buscar produtos em <strong>Ofertas → Buscar nas lojas</strong> e gerar
        links com a sua comissão. As credenciais são só da sua empresa, ficam criptografadas e a chave secreta não é exibida de novo.
      </Typography.Paragraph>
      {!admin && <Alert type="info" showIcon style={{ marginBottom: 16 }}
        message="Só administradores conectam ou alteram as lojas. Você pode buscar produtos nas que já estão conectadas." />}
      {stores.isError && <Alert type="error" showIcon message={errorMessage(stores.error)}
        action={<Button onClick={() => void stores.refetch()}>Tentar novamente</Button>} />}
      {stores.isPending && <Skeleton active />}
      <Flex vertical gap={16}>
        {stores.data?.map((s) => <StoreCard key={s.marketplace} store={s} admin={admin} onEdit={() => setEditing(s)} />)}
      </Flex>
      {editing && <StoreConnectModal store={editing} onClose={() => setEditing(undefined)} />}
    </div>
  );
}

function StoreCard({ store, admin, onEdit }: { store: StoreIntegration; admin: boolean; onEdit: () => void }) {
  const { message } = App.useApp();
  const test = useStoreMutation(storesApi.test);
  const disconnect = useStoreMutation(storesApi.disconnect);

  return (
    <Card size="small">
      <Flex justify="space-between" align="center" gap={12} wrap>
        <div>
          <Space>
            <Typography.Text strong style={{ fontSize: 16 }}>{store.label}</Typography.Text>
            {!store.connected ? <Tag>Não conectada</Tag>
              : store.lastError ? <Tag color="error">Precisa de atenção</Tag> : <Tag color="success">Conectada</Tag>}
          </Space>
          {store.connected && (
            <Typography.Text type="secondary" style={{ display: 'block', fontSize: 13 }}>
              {[store.partnerTag && `Tag ${store.partnerTag}`, store.credentialId && `Credencial ${store.credentialId}`,
                store.verifiedAt && `testada em ${dateTime.format(new Date(store.verifiedAt))}`].filter(Boolean).join(' · ')}
            </Typography.Text>
          )}
        </div>
        {admin && (store.connected ? (
          <Space wrap>
            <Button loading={test.isPending} onClick={() => test.mutate(store.marketplace, {
              onSuccess: () => void message.success(`${store.label}: conexão funcionando.`),
              onError: (e) => void message.error(errorMessage(e)),
            })}>Testar</Button>
            <Button onClick={onEdit}>Alterar</Button>
            <Popconfirm title={`Desconectar a ${store.label}?`} okText="Desconectar" cancelText="Cancelar"
              description="As credenciais são apagadas. As ofertas já cadastradas continuam."
              onConfirm={() => disconnect.mutateAsync(store.marketplace).then(
                () => void message.success(`${store.label} desconectada.`), (e: unknown) => void message.error(errorMessage(e)))}>
              <Button danger>Desconectar</Button>
            </Popconfirm>
          </Space>
        ) : <Button type="primary" onClick={onEdit}>Conectar {store.label}</Button>)}
      </Flex>
      {store.lastError && <Alert type="error" showIcon message={store.lastError} style={{ marginTop: 12 }} />}
    </Card>
  );
}
