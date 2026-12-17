import { Alert, Button, Form, Typography } from 'antd';
import { LockOutlined, MailOutlined } from '@ant-design/icons';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import type { z } from 'zod';
import { errorMessage } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '../api/authApi';
import { useAuthStore } from '../authStore';
import { loginSchema } from '../schemas';

type LoginForm = z.infer<typeof loginSchema>;

export function LoginPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const setSession = useAuthStore((s) => s.setSession);
  const { control, handleSubmit } = useForm<LoginForm>({
    resolver: zodResolver(loginSchema),
    defaultValues: { email: '', password: '' },
  });

  const login = useMutation({
    mutationFn: authApi.login,
    onSuccess: (session) => {
      setSession(session);
      const from = (location.state as { from?: string } | null)?.from;
      navigate(from && from !== '/entrar' ? from : '/', { replace: true });
    },
  });

  return (
    <>
      <Typography.Title level={3} style={{ marginTop: 0 }}>
        Entrar
      </Typography.Title>
      <Typography.Paragraph type="secondary">Acesse o painel da sua conta.</Typography.Paragraph>

      {login.isError && (
        <Alert type="error" showIcon message={errorMessage(login.error)} style={{ marginBottom: 16 }} />
      )}

      <Form layout="vertical" onFinish={handleSubmit((v) => login.mutate(v))} requiredMark={false}>
        <FormField control={control} name="email" label="E-mail" type="email" autoComplete="email"
          prefix={<MailOutlined />} autoFocus />
        <FormField control={control} name="password" label="Senha" type="password"
          autoComplete="current-password" prefix={<LockOutlined />} />
        <div style={{ textAlign: 'right', marginTop: -8, marginBottom: 16 }}>
          <Link to="/esqueci-senha">Esqueci minha senha</Link>
        </div>
        <Button type="primary" htmlType="submit" size="large" block loading={login.isPending}>
          Entrar
        </Button>
      </Form>

      <Typography.Paragraph style={{ marginTop: 24, marginBottom: 0, textAlign: 'center' }}>
        Ainda não tem conta? <Link to="/cadastro">Criar conta</Link>
      </Typography.Paragraph>
    </>
  );
}
