import { Alert, App, Button, Empty, Flex, List, Popconfirm, Skeleton, Typography } from 'antd';
import { ChromeOutlined, DownloadOutlined } from '@ant-design/icons';
import { brand } from '@/app/theme';
import { errorMessage } from '@/shared/api/http';
import { useExtensionSessions, useRevokeExtension } from '../api/extensionApi';
import extension from '../extension.json';

const dateTime = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' });

export function ExtensionTab() {
  const { message } = App.useApp();
  const { data, isLoading, error } = useExtensionSessions();
  const revoke = useRevokeExtension();

  return (
    <div style={{ maxWidth: 640 }}>
      <Typography.Paragraph type="secondary">
        A extensão do Chrome lê produtos da Amazon, Mercado Livre e Shopee, cria a oferta aqui no Grupromo e pode
        incluí-la numa campanha em andamento. Ela só tem acesso a ofertas, imagens e campanhas, nunca a grupos, números ou usuários.
      </Typography.Paragraph>

      <div style={{ background: brand.background, border: `1px solid ${brand.border}`, borderRadius: 10, padding: 20, marginBottom: 24 }}>
        <Flex justify="space-between" align="center" gap={12} wrap>
          <div>
            <Typography.Text strong style={{ display: 'block' }}>Instalar no computador</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>Versão {extension.version} · Google Chrome</Typography.Text>
          </div>
          <Button type="primary" icon={<DownloadOutlined />} href="/downloads/grupromo-extensao.zip" download="grupromo-extensao.zip">
            Baixar extensão
          </Button>
        </Flex>
        <ol style={{ margin: '16px 0 0', paddingLeft: 20, lineHeight: 1.9 }}>
          <li>Baixe o arquivo e <strong>extraia o zip</strong> em uma pasta que você não vá apagar.</li>
          <li>No Chrome, abra <Typography.Text code copyable>chrome://extensions</Typography.Text></li>
          <li>Ligue o <strong>Modo do desenvolvedor</strong>, no canto superior direito.</li>
          <li>Clique em <strong>Carregar sem compactação</strong> e escolha a pasta <strong>grupromo-extensao</strong>.</li>
          <li>Abra a extensão e entre com o mesmo e-mail e senha do Grupromo.</li>
        </ol>
        <Typography.Paragraph type="secondary" style={{ margin: '12px 0 0', fontSize: 12 }}>
          Para atualizar, baixe de novo, substitua os arquivos na mesma pasta e clique em recarregar em chrome://extensions.
        </Typography.Paragraph>
      </div>

      {error && <Alert type="error" showIcon message={errorMessage(error)} style={{ marginBottom: 16 }} />}
      {isLoading ? (
        <Skeleton active />
      ) : (
        <List
          header={<Typography.Text strong>Navegadores conectados</Typography.Text>}
          bordered
          dataSource={data ?? []}
          locale={{ emptyText: <Empty description="Nenhuma extensão conectada." /> }}
          renderItem={(s) => (
            <List.Item
              actions={[
                <Popconfirm
                  key="revoke"
                  title="Desconectar esta extensão?"
                  description="Ela vai pedir e-mail e senha de novo."
                  okText="Desconectar"
                  cancelText="Cancelar"
                  onConfirm={() =>
                    revoke.mutateAsync(s.id).then(
                      () => message.success('Extensão desconectada.'),
                      (e) => message.error(errorMessage(e)),
                    )
                  }
                >
                  <Button danger size="small">Desconectar</Button>
                </Popconfirm>,
              ]}
            >
              <List.Item.Meta
                avatar={<ChromeOutlined style={{ fontSize: 22, color: '#2563EB' }} />}
                title={s.device}
                description={`Conectada em ${dateTime.format(new Date(s.createdAt))} · ${
                  s.lastUsedAt ? `último uso ${dateTime.format(new Date(s.lastUsedAt))}` : 'ainda não usada'
                }`}
              />
            </List.Item>
          )}
        />
      )}
      <Typography.Paragraph type="secondary" style={{ marginTop: 12, fontSize: 12 }}>
        Trocar a senha também desconecta todas as extensões.
      </Typography.Paragraph>
    </div>
  );
}
