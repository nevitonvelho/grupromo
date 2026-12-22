import { useEffect, useState } from 'react';
import { Alert, App, Button, Flex, Form, Modal, Popconfirm, Select, Space, Table, Tag, Typography } from 'antd';
import { DeleteOutlined, EditOutlined, PlusOutlined } from '@ant-design/icons';
import { zodResolver } from '@hookform/resolvers/zod';
import dayjs from 'dayjs';
import { Controller, useForm } from 'react-hook-form';
import { z } from 'zod';
import { errorMessage } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { ROLE_LABELS, type Role } from '@/features/auth/api/types';
import { emailSchema, passwordSchema } from '@/features/auth/schemas';
import { useAuthStore } from '@/features/auth/authStore';
import { useCompanyUsers, useUsersMutation, usersApi, type CompanyUser, type UserStatus } from '../api/usersApi';

const ROLE_OPTIONS = [
  { value: 'TENANT_ADMIN', label: 'Administrador — gerencia usuários e configurações' },
  { value: 'TENANT_USER', label: 'Operador — usa o painel no dia a dia' },
];

const createSchema = z.object({
  name: z.string().trim().min(1, 'Informe o nome').max(120),
  email: emailSchema,
  password: passwordSchema,
  role: z.enum(['TENANT_ADMIN', 'TENANT_USER']),
});
const editSchema = z.object({
  name: z.string().trim().min(1, 'Informe o nome').max(120),
  role: z.enum(['TENANT_ADMIN', 'TENANT_USER']),
  status: z.enum(['ACTIVE', 'DISABLED']),
});
type CreateForm = z.infer<typeof createSchema>;
type EditForm = z.infer<typeof editSchema>;

export function UsersTab() {
  const { message } = App.useApp();
  const me = useAuthStore((s) => s.user);
  const users = useCompanyUsers();
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState<CompanyUser | null>(null);
  const remove = useUsersMutation(usersApi.remove);

  return (
    <>
      <Flex justify="space-between" align="center" wrap gap={12} style={{ marginBottom: 16 }}>
        <Typography.Text type="secondary">Pessoas da sua empresa com acesso ao Grupromo.</Typography.Text>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreating(true)}>Adicionar usuário</Button>
      </Flex>
      {users.isError && <Alert type="error" showIcon message={errorMessage(users.error)} style={{ marginBottom: 16 }} />}
      <Table<CompanyUser>
        rowKey="id"
        loading={users.isPending}
        dataSource={users.data}
        pagination={false}
        scroll={{ x: 640 }}
        columns={[
          {
            title: 'Nome', dataIndex: 'name',
            render: (name: string, u) => (
              <div>
                <div>{name}{u.id === me?.id && <Tag style={{ marginLeft: 8 }}>Você</Tag>}</div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>{u.email}</Typography.Text>
              </div>
            ),
          },
          { title: 'Perfil', dataIndex: 'role', render: (r: Role) => ROLE_LABELS[r] },
          {
            title: 'Situação', dataIndex: 'status',
            render: (s: UserStatus) => <Tag color={s === 'ACTIVE' ? 'success' : 'default'}>{s === 'ACTIVE' ? 'Ativo' : 'Desativado'}</Tag>,
          },
          {
            title: 'Último acesso', dataIndex: 'lastLoginAt',
            render: (d?: string) => (d ? dayjs(d).format('DD/MM/YYYY HH:mm') : '—'),
          },
          {
            title: '', key: 'actions', align: 'right',
            render: (_, u) => (
              <Space>
                <Button type="text" icon={<EditOutlined />} onClick={() => setEditing(u)} aria-label={`Editar ${u.name}`} />
                {u.id !== me?.id && (
                  <Popconfirm title={`Excluir ${u.name}?`} okText="Excluir" cancelText="Cancelar" okButtonProps={{ danger: true }}
                    onConfirm={() => remove.mutateAsync(u.id).then(() => message.success('Usuário excluído'))
                      .catch((e) => message.error(errorMessage(e)))}>
                    <Button type="text" danger icon={<DeleteOutlined />} aria-label={`Excluir ${u.name}`} />
                  </Popconfirm>
                )}
              </Space>
            ),
          },
        ]}
      />
      <CreateUserModal open={creating} onClose={() => setCreating(false)} />
      <EditUserModal user={editing} onClose={() => setEditing(null)} />
    </>
  );
}

function CreateUserModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { message } = App.useApp();
  const create = useUsersMutation(usersApi.create);
  const { control, handleSubmit, reset } = useForm<CreateForm>({
    resolver: zodResolver(createSchema),
    defaultValues: { name: '', email: '', password: '', role: 'TENANT_USER' },
  });
  useEffect(() => {
    if (open) { reset(); create.reset(); }
  }, [open]); // eslint-disable-line react-hooks/exhaustive-deps

  const submit = handleSubmit((v) => create.mutate(v, {
    onSuccess: () => { message.success('Usuário criado. Informe a senha inicial a ele com segurança.'); onClose(); },
  }));

  return (
    <Modal open={open} title="Adicionar usuário" okText="Criar usuário" cancelText="Cancelar" onOk={submit} onCancel={onClose}
      confirmLoading={create.isPending} destroyOnHidden>
      {create.isError && <Alert type="error" showIcon message={errorMessage(create.error)} style={{ marginBottom: 16 }} />}
      <Form layout="vertical" onFinish={submit} requiredMark={false}>
        <FormField control={control} name="name" label="Nome" autoFocus maxLength={120} />
        <FormField control={control} name="email" label="E-mail" type="email" autoComplete="off" />
        <FormField control={control} name="password" label="Senha inicial" type="password" autoComplete="new-password"
          extra="A pessoa poderá trocá-la em Configurações › Segurança." />
        <Controller control={control} name="role" render={({ field }) => (
          <Form.Item label="Perfil"><Select {...field} options={ROLE_OPTIONS} size="large" /></Form.Item>
        )} />
      </Form>
    </Modal>
  );
}

function EditUserModal({ user, onClose }: { user: CompanyUser | null; onClose: () => void }) {
  const { message } = App.useApp();
  const update = useUsersMutation(({ id, body }: { id: string; body: EditForm }) => usersApi.update(id, body));
  const { control, handleSubmit, reset } = useForm<EditForm>({ resolver: zodResolver(editSchema) });
  useEffect(() => {
    if (user) {
      reset({ name: user.name, role: user.role === 'TENANT_ADMIN' ? 'TENANT_ADMIN' : 'TENANT_USER', status: user.status });
      update.reset();
    }
  }, [user]); // eslint-disable-line react-hooks/exhaustive-deps

  const submit = handleSubmit((body) => user && update.mutate({ id: user.id, body }, {
    onSuccess: () => { message.success('Usuário atualizado'); onClose(); },
  }));

  return (
    <Modal open={user !== null} title="Editar usuário" okText="Salvar" cancelText="Cancelar" onOk={submit} onCancel={onClose}
      confirmLoading={update.isPending} destroyOnHidden>
      {update.isError && <Alert type="error" showIcon message={errorMessage(update.error)} style={{ marginBottom: 16 }} />}
      <Form layout="vertical" onFinish={submit} requiredMark={false}>
        <FormField control={control} name="name" label="Nome" maxLength={120} />
        <Controller control={control} name="role" render={({ field }) => (
          <Form.Item label="Perfil"><Select {...field} options={ROLE_OPTIONS} size="large" /></Form.Item>
        )} />
        <Controller control={control} name="status" render={({ field }) => (
          <Form.Item label="Situação" extra="Usuários desativados perdem o acesso imediatamente.">
            <Select {...field} size="large" options={[{ value: 'ACTIVE', label: 'Ativo' }, { value: 'DISABLED', label: 'Desativado' }]} />
          </Form.Item>
        )} />
      </Form>
    </Modal>
  );
}
