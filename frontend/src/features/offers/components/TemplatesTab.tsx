import { useState } from 'react';
import { Alert, App, Button, Card, Col, Dropdown, Flex, Row, Skeleton, Tag, Typography } from 'antd';
import { DeleteOutlined, EditOutlined, MoreOutlined, PlusOutlined, StarOutlined } from '@ant-design/icons';
import { errorMessage } from '@/shared/api/http';
import { offerKeys, templatesApi, useInvalidatingMutation, useTemplates, type MessageTemplate } from '../api/offersApi';
import { TemplateEditorModal } from './TemplateEditorModal';
import { WhatsAppText } from './WhatsAppText';

export function TemplatesTab() {
  const { message, modal } = App.useApp();
  const templates = useTemplates();
  const [editing, setEditing] = useState<MessageTemplate | 'new' | null>(null);
  const makeDefault = useInvalidatingMutation(templatesApi.makeDefault, [[...offerKeys.templates]]);
  const remove = useInvalidatingMutation(templatesApi.remove, [[...offerKeys.templates]]);

  const run = async (action: () => Promise<unknown>, success: string) => {
    try {
      await action();
      message.success(success);
    } catch (e) {
      message.error(errorMessage(e));
    }
  };

  return (
    <>
      <Flex justify="space-between" align="center" wrap gap={12} style={{ marginBottom: 16 }}>
        <Typography.Text type="secondary">
          O modelo padrão é usado nas prévias e sugerido nas campanhas. Na campanha você ainda pode ajustar o texto.
        </Typography.Text>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing('new')}>Novo modelo</Button>
      </Flex>

      {templates.isError && <Alert type="error" showIcon message="Não foi possível carregar os modelos"
        description={errorMessage(templates.error)} />}

      <Row gutter={[16, 16]}>
        {templates.isPending && [0, 1].map((i) => <Col key={i} xs={24} md={12} xl={8}><Card><Skeleton active /></Card></Col>)}
        {templates.data?.map((t) => (
          <Col key={t.id} xs={24} md={12} xl={8}>
            <Card style={{ height: '100%' }} styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12, height: '100%' } }}>
              <Flex justify="space-between" align="center" gap={8}>
                <Flex gap={8} align="center" style={{ minWidth: 0 }}>
                  <Typography.Text strong ellipsis>{t.name}</Typography.Text>
                  {t.isDefault && <Tag color="green">Padrão</Tag>}
                </Flex>
                <Dropdown trigger={['click']} menu={{ items: [
                  { key: 'edit', icon: <EditOutlined />, label: 'Editar', onClick: () => setEditing(t) },
                  ...(!t.isDefault ? [
                    { key: 'default', icon: <StarOutlined />, label: 'Definir como padrão',
                      onClick: () => void run(() => makeDefault.mutateAsync(t.id), `“${t.name}” agora é o modelo padrão`) },
                    { type: 'divider' as const },
                    { key: 'delete', danger: true, icon: <DeleteOutlined />, label: 'Excluir',
                      onClick: () => modal.confirm({
                        title: `Excluir o modelo “${t.name}”?`, okText: 'Excluir', okButtonProps: { danger: true }, cancelText: 'Cancelar',
                        onOk: () => run(() => remove.mutateAsync(t.id), 'Modelo excluído'),
                      }) },
                  ] : []),
                ] }}>
                  <Button type="text" size="small" icon={<MoreOutlined />} aria-label={`Ações do modelo ${t.name}`} />
                </Dropdown>
              </Flex>
              <div style={{ background: '#F8FAFC', borderRadius: 8, padding: 12, fontSize: 13, whiteSpace: 'pre-wrap',
                maxHeight: 220, overflow: 'hidden', flex: 1, maskImage: 'linear-gradient(180deg,#000 80%,transparent)' }}>
                <WhatsAppText text={t.body} />
              </div>
              <Button onClick={() => setEditing(t)} icon={<EditOutlined />}>Editar</Button>
            </Card>
          </Col>
        ))}
      </Row>

      {editing !== null && <TemplateEditorModal key={editing === 'new' ? 'new' : editing.id}
        template={editing === 'new' ? undefined : editing}
        onClose={(saved) => {
          setEditing(null);
          if (saved) message.success('Modelo salvo');
        }} />}
    </>
  );
}
