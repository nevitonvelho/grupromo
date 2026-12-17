import { Form, Input } from 'antd';
import type { ReactNode } from 'react';
import { Controller, type Control, type FieldValues, type Path } from 'react-hook-form';

interface FormFieldProps<T extends FieldValues> {
  control: Control<T>;
  name: Path<T>;
  label: string;
  type?: 'text' | 'email' | 'password';
  placeholder?: string;
  autoComplete?: string;
  prefix?: ReactNode;
  extra?: ReactNode;
  autoFocus?: boolean;
  maxLength?: number;
}

/** Campo de texto Ant Design ligado ao React Hook Form, com a mensagem de erro do Zod. */
export function FormField<T extends FieldValues>({
  control,
  name,
  label,
  type = 'text',
  placeholder,
  autoComplete,
  prefix,
  extra,
  autoFocus,
  maxLength,
}: FormFieldProps<T>) {
  return (
    <Controller
      control={control}
      name={name}
      render={({ field, fieldState }) => {
        const common = {
          ...field,
          id: String(name),
          placeholder,
          autoComplete,
          prefix,
          autoFocus,
          maxLength,
          size: 'large' as const,
          status: fieldState.error ? ('error' as const) : undefined,
        };
        return (
          <Form.Item
            label={label}
            htmlFor={String(name)}
            validateStatus={fieldState.error ? 'error' : undefined}
            help={fieldState.error?.message}
            extra={extra}
          >
            {type === 'password' ? (
              <Input.Password {...common} />
            ) : (
              // E-mail como texto com teclado de e-mail: a validação (e a mensagem) é a do formulário,
              // não o balão nativo do navegador.
              <Input {...common} type="text" inputMode={type === 'email' ? 'email' : undefined} />
            )}
          </Form.Item>
        );
      }}
    />
  );
}
