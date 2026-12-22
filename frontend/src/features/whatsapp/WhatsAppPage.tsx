import { useState } from 'react';
import { Alert, App, Button, Card, Col, Empty, Result, Row, Skeleton } from 'antd';
import { PlusOutlined, ReloadOutlined, WhatsAppOutlined } from '@ant-design/icons';
import { useQueryClient } from '@tanstack/react-query';
import { PageHeader } from '@/shared/components/PageHeader';
import { errorMessage, problemOf } from '@/shared/api/http';
import { useInstanceMutation, useInstances, whatsappApi, whatsappKeys, type WhatsAppInstance } from './api/whatsappApi';
import { useCapacity } from './api/capacityApi';
import { CapacityCard } from './components/CapacityCard';
import { ConnectModal } from './components/ConnectModal';
import { InstanceCard } from './components/InstanceCard';
import { NameModal } from './components/NameModal';

export function WhatsAppPage() {
  const { message, modal } = App.useApp();
  const client = useQueryClient();
  const instances = useInstances();
  const capacity = useCapacity();
  const [adding, setAdding] = useState(false);
  const [renaming, setRenaming] = useState<WhatsAppInstance | null>(null);
  const [connecting, setConnecting] = useState<WhatsAppInstance | null>(null);
  const [busyId, setBusyId] = useState<string>();

  const create = useInstanceMutation(whatsappApi.create);
  const rename = useInstanceMutation(({ id, name }: { id: string; name: string }) => whatsappApi.rename(id, name));
  const disconnect = useInstanceMutation(whatsappApi.disconnect);
  const remove = useInstanceMutation(whatsappApi.remove);

  const runOn = async (id: string, action: () => Promise<unknown>, success: string) => {
    setBusyId(id);
    try {
      await action();
      message.success(success);
    } catch (e) {
      message.error(errorMessage(e));
    } finally {
      setBusyId(undefined);
    }
  };

  if (instances.isError && problemOf(instances.error)?.code === 'tenant-required') {
    return (
      <Result status="info" title="Disponível para contas de clientes"
        subTitle="Os números de WhatsApp pertencem às contas dos clientes." />
    );
  }

  const list = instances.data ?? [];

  return (
    <>
      <PageHeader
        title="WhatsApp"
        subtitle="Conecte os números que vão publicar suas ofertas nos grupos."
        actions={
          <>
            <Button icon={<ReloadOutlined />} onClick={() => void client.invalidateQueries({ queryKey: whatsappKeys.all })}
              loading={instances.isFetching} aria-label="Atualizar lista" />
            {list.length > 0 && (
              <Button type="primary" icon={<PlusOutlined />} onClick={() => setAdding(true)}>
                Adicionar número
              </Button>
            )}
          </>
        }
      />

      {instances.isPending && (
        <Row gutter={[16, 16]}>
          {[0, 1, 2].map((i) => (
            <Col key={i} xs={24} md={12} xl={8}><Card><Skeleton active /></Card></Col>
          ))}
        </Row>
      )}

      {instances.isError && (
        <Alert type="error" showIcon message="Não foi possível carregar seus números" description={errorMessage(instances.error)}
          action={<Button onClick={() => void instances.refetch()}>Tentar novamente</Button>} />
      )}

      {instances.isSuccess && list.length === 0 && (
        <Card>
          <Empty
            image={<WhatsAppOutlined style={{ fontSize: 56, color: '#2563EB' }} />}
            styles={{ image: { height: 64 } }}
            description={
              <>
                <div style={{ fontWeight: 600, fontSize: 16, color: '#111827' }}>Conecte seu primeiro número</div>
                <div style={{ maxWidth: 420, margin: '4px auto 0' }}>
                  Dê um nome ao número e escaneie o QR Code com o WhatsApp do celular. Leva menos de um minuto.
                </div>
              </>
            }
          >
            <Button type="primary" size="large" icon={<PlusOutlined />} onClick={() => setAdding(true)}>
              Adicionar número
            </Button>
          </Empty>
        </Card>
      )}

      {list.length > 0 && (
        <>
          <Alert type="info" showIcon closable style={{ marginBottom: 16 }}
            message="Use números que você administra e publique apenas em grupos onde tem autorização. Envios em excesso podem levar o WhatsApp a restringir o número." />
          <CapacityCard />
          <Row gutter={[16, 16]}>
            {list.map((instance) => (
              <Col key={instance.id} xs={24} md={12} xl={8}>
                <InstanceCard
                  instance={instance}
                  usage={capacity.data?.numbers.find((n) => n.id === instance.id)}
                  busy={busyId === instance.id}
                  onConnect={() => setConnecting(instance)}
                  onDisconnect={() => void runOn(instance.id, () => disconnect.mutateAsync(instance.id), 'Número desconectado')}
                  onRename={() => setRenaming(instance)}
                  onDelete={() =>
                    modal.confirm({
                      title: `Excluir “${instance.name}”?`,
                      content: 'A conexão com o WhatsApp será encerrada e o número removido do Grupromo.',
                      okText: 'Excluir',
                      okButtonProps: { danger: true },
                      cancelText: 'Cancelar',
                      onOk: () => runOn(instance.id, () => remove.mutateAsync(instance.id), 'Número excluído'),
                    })
                  }
                />
              </Col>
            ))}
          </Row>
        </>
      )}

      <NameModal
        open={adding}
        title="Adicionar número"
        okText="Continuar"
        loading={create.isPending}
        error={create.isError ? errorMessage(create.error) : undefined}
        onCancel={() => { setAdding(false); create.reset(); }}
        onSubmit={(name) =>
          create.mutate(name, {
            onSuccess: (instance) => {
              setAdding(false);
              create.reset();
              setConnecting(instance);
            },
          })
        }
      />

      <NameModal
        open={renaming !== null}
        title="Renomear número"
        okText="Salvar"
        initialName={renaming?.name}
        loading={rename.isPending}
        error={rename.isError ? errorMessage(rename.error) : undefined}
        onCancel={() => { setRenaming(null); rename.reset(); }}
        onSubmit={(name) =>
          renaming && rename.mutate({ id: renaming.id, name }, {
            onSuccess: () => { setRenaming(null); rename.reset(); message.success('Nome atualizado'); },
          })
        }
      />

      <ConnectModal instance={connecting} onClose={() => setConnecting(null)} />
    </>
  );
}
