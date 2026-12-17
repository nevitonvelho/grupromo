import { Alert, App, Button, Form, Typography } from 'antd';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import type { z } from 'zod';
import { errorMessage, problemOf } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '@/features/auth/api/authApi';
import { changePasswordSchema } from '@/features/auth/schemas';

type ChangeForm = z.infer<typeof changePasswordSchema>;

export function SecurityTab() {
  const { message } = App.useApp();
  const { control, handleSubmit, reset, setError } = useForm<ChangeForm>({
    resolver: zodResolver(changePasswordSchema),
    defaultValues: { currentPassword: '', newPassword: '', confirmPassword: '' },
  });
  const change = useMutation({
    mutationFn: (v: ChangeForm) => authApi.changePassword(v.currentPassword, v.newPassword),
    onSuccess: () => {
      reset();
      message.success('Senha alterada. As outras sessões foram encerradas.');
    },
    onError: (e) => {
      if (problemOf(e)?.code === 'wrong-password') setError('currentPassword', { message: problemOf(e)?.detail });
    },
  });

  return (
    <div style={{ maxWidth: 480 }}>
      <Typography.Paragraph type="secondary">
        Ao trocar a senha, você continua conectado aqui e as sessões em outros aparelhos são encerradas.
      </Typography.Paragraph>
      {change.isError && problemOf(change.error)?.code !== 'wrong-password' && (
        <Alert type="error" showIcon message={errorMessage(change.error)} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical" onFinish={handleSubmit((v) => change.mutate(v))} requiredMark={false}>
        <FormField control={control} name="currentPassword" label="Senha atual" type="password" autoComplete="current-password" />
        <FormField control={control} name="newPassword" label="Nova senha" type="password" autoComplete="new-password"
          extra="Mínimo de 8 caracteres." />
        <FormField control={control} name="confirmPassword" label="Confirme a nova senha" type="password" autoComplete="new-password" />
        <Button type="primary" htmlType="submit" loading={change.isPending}>Alterar senha</Button>
      </Form>
    </div>
  );
}
