import { App, Button, Descriptions, Form } from 'antd';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { errorMessage } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '@/features/auth/api/authApi';
import { ROLE_LABELS } from '@/features/auth/api/types';
import { useAuthStore } from '@/features/auth/authStore';

const schema = z.object({ name: z.string().trim().min(1, 'Informe seu nome').max(120) });
type ProfileForm = z.infer<typeof schema>;

export function ProfileTab() {
  const { message } = App.useApp();
  const { user, setUser } = useAuthStore();
  const { control, handleSubmit, formState } = useForm<ProfileForm>({
    resolver: zodResolver(schema),
    values: { name: user?.name ?? '' },
  });
  const save = useMutation({
    mutationFn: (v: ProfileForm) => authApi.updateProfile(v.name.trim()),
    onSuccess: (me) => {
      setUser(me);
      message.success('Perfil atualizado');
    },
    onError: (e) => message.error(errorMessage(e)),
  });

  if (!user) return null;
  return (
    <div style={{ maxWidth: 480 }}>
      <Descriptions column={1} size="small" style={{ marginBottom: 24 }}>
        <Descriptions.Item label="E-mail">{user.email}</Descriptions.Item>
        <Descriptions.Item label="Perfil">{ROLE_LABELS[user.role]}</Descriptions.Item>
        {user.tenant && <Descriptions.Item label="Empresa">{user.tenant.name}</Descriptions.Item>}
      </Descriptions>
      <Form layout="vertical" onFinish={handleSubmit((v) => save.mutate(v))} requiredMark={false}>
        <FormField control={control} name="name" label="Seu nome" autoComplete="name" maxLength={120} />
        <Button type="primary" htmlType="submit" loading={save.isPending} disabled={!formState.isDirty}>
          Salvar
        </Button>
      </Form>
    </div>
  );
}
