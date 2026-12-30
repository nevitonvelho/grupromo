import type { ReactNode } from 'react';
import { Alert, App, Flex, Form, Input, Modal, Select, Typography } from 'antd';
import { errorMessage, problemOf } from '@/shared/api/http';
import { storesApi, useStoreMutation, type ConnectInput, type StoreId, type StoreIntegration } from '../api/storesApi';
import { StoreLogo } from './StoreLogo';

const TEXT: Record<Exclude<StoreId, 'MERCADO_LIVRE'>, { id: string; secret: string; steps: ReactNode }> = {
  AMAZON: {
    id: 'Credential ID', secret: 'Credential Secret',
    steps: <>
      <li>Entre no <a href="https://associados.amazon.com.br" target="_blank" rel="noopener noreferrer">Amazon Associados</a> com a conta principal.</li>
      <li>Abra <strong>Ferramentas → Creators API</strong>, crie uma aplicação e uma credencial.</li>
      <li>Copie o Credential ID, o Secret (aparece uma vez só) e a versão.</li>
      <li>As chaves antigas da PA-API (Access Key) não funcionam aqui. A Amazon só libera a API para contas com 10 vendas qualificadas em 30 dias.</li>
    </>,
  },
  SHOPEE: {
    id: 'App ID', secret: 'Senha da API (Secret)',
    steps: <>
      <li>Entre no <a href="https://affiliate.shopee.com.br" target="_blank" rel="noopener noreferrer">portal de afiliados da Shopee</a>.</li>
      <li>Abra a área <strong>Open API</strong>. Se ela não aparecer, peça a liberação ao suporte de afiliados.</li>
      <li>Copie o App ID e a senha.</li>
    </>,
  },
};

const VERSIONS = ['3.1', '3.2', '3.3', '2.1', '2.2', '2.3'].map((value) => ({
  value, label: value === '3.1' ? '3.1 (contas novas do Brasil)' : value,
}));

export function StoreConnectModal({ store, onClose }: { store: StoreIntegration & { marketplace: keyof typeof TEXT }; onClose: () => void }) {
  const { message } = App.useApp();
  const [form] = Form.useForm<ConnectInput>();
  const connect = useStoreMutation((input: ConnectInput) => storesApi.connect(store.marketplace, input));
  const credentialId = Form.useWatch('credentialId', form);
  const keepsSecret = store.connected && credentialId?.trim() === store.credentialId;
  const text = TEXT[store.marketplace];
  const required = (what: string) => [{ required: true, whitespace: true, message: `Informe ${what}` }];

  const submit = (values: ConnectInput) => connect.mutate(values, {
    onSuccess: () => {
      void message.success(`${store.label} conectada.`);
      onClose();
    },
    onError: (e) => {
      const errors = problemOf(e)?.errors;
      if (errors) form.setFields(Object.entries(errors).map(([name, m]) => ({ name: name as keyof ConnectInput, errors: [m] })));
    },
  });

  return (
    <Modal open title={<Flex align="center" gap={10}><StoreLogo store={store.marketplace} size={24} />Conectar {store.label}</Flex>} onCancel={onClose} onOk={() => form.submit()} okText="Testar e salvar"
      cancelText="Cancelar" confirmLoading={connect.isPending} destroyOnHidden>
      <ol style={{ paddingLeft: 20, lineHeight: 1.7 }}>{text.steps}</ol>
      {connect.isError && <Alert type="error" showIcon message={errorMessage(connect.error)} style={{ marginBottom: 16 }} />}
      <Form form={form} layout="vertical" onFinish={submit} autoComplete="off" initialValues={{
        credentialId: store.credentialId ?? '', secret: '', partnerTag: store.partnerTag ?? '',
        credentialVersion: store.credentialVersion ?? '3.1',
      }}>
        <Form.Item name="credentialId" label={text.id} rules={required(`o ${text.id}`)}>
          <Input maxLength={200} autoComplete="off" spellCheck={false} />
        </Form.Item>
        <Form.Item name="secret" label={text.secret} rules={keepsSecret ? [] : required('a chave secreta')}
          extra={keepsSecret ? 'Deixe em branco para manter a chave salva.' : undefined}>
          <Input.Password maxLength={400} autoComplete="new-password" />
        </Form.Item>
        {store.marketplace === 'AMAZON' && <>
          <Form.Item name="credentialVersion" label="Versão da credencial" rules={required('a versão')}>
            <Select options={VERSIONS} />
          </Form.Item>
          <Form.Item name="partnerTag" label="Tag de associado" rules={required('a sua tag')}
            extra="A tag que recebe a comissão, da mesma conta das credenciais.">
            <Input maxLength={64} placeholder="minhaloja-20" spellCheck={false} />
          </Form.Item>
        </>}
      </Form>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Antes de salvar, fazemos uma consulta de teste na {store.label}.
      </Typography.Text>
    </Modal>
  );
}
