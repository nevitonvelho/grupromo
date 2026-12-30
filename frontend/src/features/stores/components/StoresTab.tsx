import { useState } from 'react';
import { Alert, App, Button, Card, Flex, Popconfirm, Skeleton, Space, Tag, Typography } from 'antd';
import { useAuthStore } from '@/features/auth/authStore';
import { errorMessage } from '@/shared/api/http';
import { storesApi, useStoreMutation, useStores, type StoreIntegration } from '../api/storesApi';
import { StoreConnectModal } from './StoreConnectModal';
import { StoreLogo } from './StoreLogo';

/** As credenciais da Amazon são longas; o final basta para reconhecer qual está em uso. */
const shortId = (id: string) => (id.length > 16 ? `…${id.slice(-6)}` : id);

type ApiStore = StoreIntegration & { marketplace: 'AMAZON' | 'SHOPEE' };
/** O Mercado Livre não tem chaves para digitar: a conexão vem da extensão. */
const isApiStore = (s: StoreIntegration): s is ApiStore => s.marketplace !== 'MERCADO_LIVRE';

const dateTime = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' });

/** Configurações → Lojas: cada empresa conecta as próprias contas de afiliado. */
export function StoresTab() {
  const admin = useAuthStore((s) => s.user?.role === 'TENANT_ADMIN');
  const stores = useStores();
  const [editing, setEditing] = useState<ApiStore>();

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
        {stores.data?.map((s) => <StoreCard key={s.marketplace} store={s} admin={admin} onEdit={() => isApiStore(s) && setEditing(s)} />)}
      </Flex>
      {editing && <StoreConnectModal store={editing} onClose={() => setEditing(undefined)} />}
    </div>
  );
}

function StoreCard({ store, admin, onEdit }: { store: StoreIntegration; admin: boolean; onEdit: () => void }) {
  const { message } = App.useApp();
  const api = isApiStore(store);
  const test = useStoreMutation(storesApi.test);
  const disconnect = useStoreMutation(storesApi.disconnect);

  return (
    <Card size="small">
      <Flex justify="space-between" align="center" gap={12} wrap>
        <Flex align="center" gap={14}>
          <Flex align="center" justify="center" style={{
            width: 48, height: 48, flex: 'none', background: '#fff', border: '1px solid #E2E8F0', borderRadius: 12,
          }}><StoreLogo store={store.marketplace} size={28} /></Flex>
          <div>
            <Space>
              <Typography.Text strong style={{ fontSize: 16 }}>{store.label}</Typography.Text>
              {!store.connected ? <Tag>Não conectada</Tag>
                : store.lastError ? <Tag color="error">Precisa de atenção</Tag> : <Tag color="success">Conectada</Tag>}
            </Space>
            {store.connected && (
              <Typography.Text type="secondary" style={{ display: 'block', fontSize: 13 }}>
                {[store.partnerTag && `Tag ${store.partnerTag}`, api && store.credentialId && `Credencial ${shortId(store.credentialId)}`]
                  .filter(Boolean).join(' · ')}
                {store.verifiedAt && <div>Testada em {dateTime.format(new Date(store.verifiedAt))}</div>}
              </Typography.Text>
            )}
          </div>
        </Flex>
        {admin && (store.connected ? (
          <Space wrap>
            <Button loading={test.isPending} onClick={() => test.mutate(store.marketplace, {
              onSuccess: () => void message.success(`${store.label}: conexão funcionando.`),
              onError: (e) => void message.error(errorMessage(e)),
            })}>Testar</Button>
            {api && <Button onClick={onEdit}>Alterar</Button>}
            <Popconfirm title={`Desconectar ${api ? 'a' : 'o'} ${store.label}?`} okText="Desconectar" cancelText="Cancelar"
              description={`${api ? 'As credenciais são apagadas' : 'O login salvo aqui é apagado'}. As ofertas já cadastradas continuam.`}
              onConfirm={() => disconnect.mutateAsync(store.marketplace).then(
                () => void message.success(`${store.label} desconectada.`), (e: unknown) => void message.error(errorMessage(e)))}>
              <Button danger>Desconectar</Button>
            </Popconfirm>
          </Space>
        ) : api && <Button type="primary" onClick={onEdit}>Conectar {store.label}</Button>)}
      </Flex>
      {!api && admin && (!store.connected || store.lastError) && (
        <Typography.Paragraph type="secondary" style={{ margin: '12px 0 0', fontSize: 13 }}>
          Para gerar os seus links do Mercado Livre com o computador desligado, abra o painel da extensão do Grupromo, vá em <strong>Ajustes
          de afiliado</strong> e clique em <strong>Enviar meu login do Mercado Livre</strong>. O login dá acesso à sua conta:
          fica criptografado aqui e só é usado para gerar links de afiliado. O preço é conferido sem ele, pelo seu link meli.la. O Mercado Livre pode pedir
          verificação ou restringir a conta por esse uso.
        </Typography.Paragraph>
      )}
      {store.lastError && <Alert type="error" showIcon message={store.lastError} style={{ marginTop: 12 }} />}
    </Card>
  );
}
