import { useEffect } from 'react';
import { Alert, Form, Modal } from 'antd';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { FormField } from '@/shared/components/FormField';

const schema = z.object({
  name: z.string().trim().min(1, 'Informe um nome para identificar o número').max(60, 'Use no máximo 60 caracteres'),
});
type NameForm = z.infer<typeof schema>;

interface NameModalProps {
  open: boolean;
  title: string;
  okText: string;
  initialName?: string;
  loading: boolean;
  error?: string;
  onSubmit: (name: string) => void;
  onCancel: () => void;
}

/** Modal com um único campo de nome — usado para adicionar e renomear números. */
export function NameModal({ open, title, okText, initialName = '', loading, error, onSubmit, onCancel }: NameModalProps) {
  const { control, handleSubmit, reset } = useForm<NameForm>({
    resolver: zodResolver(schema),
    defaultValues: { name: initialName },
  });

  useEffect(() => {
    if (open) reset({ name: initialName });
  }, [open, initialName, reset]);

  const submit = handleSubmit((v) => onSubmit(v.name.trim()));

  return (
    <Modal open={open} title={title} okText={okText} cancelText="Cancelar" onOk={submit} onCancel={onCancel}
      confirmLoading={loading} destroyOnHidden>
      {error && <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} />}
      <Form layout="vertical" onFinish={submit} requiredMark={false}>
        <FormField control={control} name="name" label="Nome do número" autoFocus maxLength={60}
          placeholder="Ex.: Ofertas principal" extra="Só você vê este nome. Ele ajuda a identificar cada número." />
      </Form>
    </Modal>
  );
}
