import { Alert, Button, Form, Typography } from 'antd';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router-dom';
import type { z } from 'zod';
import { errorMessage, problemOf } from '@/shared/api/http';
import { FormField } from '@/shared/components/FormField';
import { authApi } from '../api/authApi';
import { useAuthStore } from '../authStore';
import { registerSchema } from '../schemas';

type RegisterForm = z.infer<typeof registerSchema>;

export function RegisterPage() {
  const navigate = useNavigate();
  const setSession = useAuthStore((s) => s.setSession);
  const { control, handleSubmit, setError } = useForm<RegisterForm>({
    resolver: zodResolver(registerSchema),
    defaultValues: { companyName: '', name: '', email: '', password: '', confirmPassword: '' },
  });

  const register = useMutation({
    mutationFn: (v: RegisterForm) =>
      authApi.register({ companyName: v.companyName, name: v.name, email: v.email, password: v.password }),
    onSuccess: (session) => {
      setSession(session);
      navigate('/whatsapp', { replace: true });
    },
    onError: (error) => {
      const problem = problemOf(error);
      if (problem?.code === 'email-in-use') setError('email', { message: problem.detail });
      Object.entries(problem?.errors ?? {}).forEach(([field, message]) =>
        setError(field as keyof RegisterForm, { message }),
      );
    },
  });

  const generalError = register.isError && !problemOf(register.error)?.errors && problemOf(register.error)?.code !== 'email-in-use';

  return (
    <>
      <Typography.Title level={3} style={{ marginTop: 0 }}>
        Criar conta
      </Typography.Title>
      <Typography.Paragraph type="secondary">
        Cadastre sua empresa e comece conectando seu WhatsApp.
      </Typography.Paragraph>

      {generalError && (
        <Alert type="error" showIcon message={errorMessage(register.error)} style={{ marginBottom: 16 }} />
      )}

      <Form layout="vertical" onFinish={handleSubmit((v) => register.mutate(v))} requiredMark={false}>
        <FormField control={control} name="companyName" label="Nome da empresa ou do seu negócio"
          autoComplete="organization" autoFocus maxLength={120} />
        <FormField control={control} name="name" label="Seu nome" autoComplete="name" maxLength={120} />
        <FormField control={control} name="email" label="E-mail" type="email" autoComplete="email" />
        <FormField control={control} name="password" label="Senha" type="password" autoComplete="new-password"
          extra="Mínimo de 8 caracteres." />
        <FormField control={control} name="confirmPassword" label="Confirme a senha" type="password"
          autoComplete="new-password" />
        <Button type="primary" htmlType="submit" size="large" block loading={register.isPending}>
          Criar conta
        </Button>
      </Form>

      <Typography.Paragraph style={{ marginTop: 24, marginBottom: 0, textAlign: 'center' }}>
        Já tem conta? <Link to="/entrar">Entrar</Link>
      </Typography.Paragraph>
    </>
  );
}
