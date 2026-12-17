import { Alert, Button, Form, Result, Typography } from 'antd';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import type { z } from 'zod';
import { errorMessage } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '../api/authApi';
import { resetSchema } from '../schemas';

type ResetForm = z.infer<typeof resetSchema>;

export function ResetPasswordPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const token = params.get('token') ?? '';
  const { control, handleSubmit } = useForm<ResetForm>({
    resolver: zodResolver(resetSchema),
    defaultValues: { newPassword: '', confirmPassword: '' },
  });
  const reset = useMutation({ mutationFn: (v: ResetForm) => authApi.resetPassword(token, v.newPassword) });

  if (!token) {
    return (
      <Result
        status="warning"
        title="Link inválido"
        subTitle="Abra o link exatamente como recebido no e-mail ou solicite um novo."
        extra={<Link to="/esqueci-senha">Solicitar novo link</Link>}
      />
    );
  }

  if (reset.isSuccess) {
    return (
      <Result
        status="success"
        title="Senha alterada"
        subTitle="Sua nova senha já está valendo. Por segurança, as outras sessões foram encerradas."
        extra={
          <Button type="primary" onClick={() => navigate('/entrar', { replace: true })}>
            Entrar
          </Button>
        }
      />
    );
  }

  return (
    <>
      <Typography.Title level={3} style={{ marginTop: 0 }}>
        Criar nova senha
      </Typography.Title>
      {reset.isError && (
        <Alert
          type="error"
          showIcon
          message={errorMessage(reset.error)}
          action={<Link to="/esqueci-senha">Novo link</Link>}
          style={{ marginBottom: 16 }}
        />
      )}
      <Form layout="vertical" onFinish={handleSubmit((v) => reset.mutate(v))} requiredMark={false}>
        <FormField control={control} name="newPassword" label="Nova senha" type="password"
          autoComplete="new-password" extra="Mínimo de 8 caracteres." autoFocus />
        <FormField control={control} name="confirmPassword" label="Confirme a nova senha" type="password"
          autoComplete="new-password" />
        <Button type="primary" htmlType="submit" size="large" block loading={reset.isPending}>
          Salvar nova senha
        </Button>
      </Form>
    </>
  );
}
