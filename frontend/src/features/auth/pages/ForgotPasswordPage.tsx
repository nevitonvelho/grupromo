import { Alert, Button, Form, Result, Typography } from 'antd';
import { MailOutlined } from '@ant-design/icons';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { Link } from 'react-router-dom';
import type { z } from 'zod';
import { errorMessage } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '../api/authApi';
import { forgotSchema } from '../schemas';

type ForgotForm = z.infer<typeof forgotSchema>;

export function ForgotPasswordPage() {
  const { control, handleSubmit, getValues } = useForm<ForgotForm>({
    resolver: zodResolver(forgotSchema),
    defaultValues: { email: '' },
  });
  const forgot = useMutation({ mutationFn: (v: ForgotForm) => authApi.forgotPassword(v.email) });

  if (forgot.isSuccess) {
    return (
      <Result
        status="success"
        title="Verifique seu e-mail"
        subTitle={`Se existir uma conta para ${getValues('email')}, enviamos um link para criar uma nova senha. O link vale por 1 hora.`}
        extra={<Link to="/entrar">Voltar para entrar</Link>}
      />
    );
  }

  return (
    <>
      <Typography.Title level={3} style={{ marginTop: 0 }}>
        Recuperar senha
      </Typography.Title>
      <Typography.Paragraph type="secondary">
        Informe o e-mail da sua conta e enviaremos um link para criar uma nova senha.
      </Typography.Paragraph>
      {forgot.isError && (
        <Alert type="error" showIcon message={errorMessage(forgot.error)} style={{ marginBottom: 16 }} />
      )}
      <Form layout="vertical" onFinish={handleSubmit((v) => forgot.mutate(v))} requiredMark={false}>
        <FormField control={control} name="email" label="E-mail" type="email" autoComplete="email"
          prefix={<MailOutlined />} autoFocus />
        <Button type="primary" htmlType="submit" size="large" block loading={forgot.isPending}>
          Enviar link
        </Button>
      </Form>
      <Typography.Paragraph style={{ marginTop: 24, marginBottom: 0, textAlign: 'center' }}>
        <Link to="/entrar">Voltar para entrar</Link>
      </Typography.Paragraph>
    </>
  );
}
