import { useRef, useState } from 'react';
import { Alert, Button, Col, Flex, Form, Input, Modal, Row, Tooltip, Typography } from 'antd';
import type { TextAreaRef } from 'antd/es/input/TextArea';
import { errorMessage, problemOf } from '@/shared/api/http';
import {
  offerKeys, templatesApi, useInvalidatingMutation, usePreview, useTemplateVariables, type MessageTemplate,
} from '../api/offersApi';
import { MessagePreview } from './MessagePreview';

/** Montado apenas enquanto aberto (o estado começa com o modelo recebido). */
interface Props {
  template?: MessageTemplate;
  onClose: (saved?: MessageTemplate) => void;
}

export function TemplateEditorModal({ template, onClose }: Props) {
  const [name, setName] = useState(template?.name ?? '');
  const [body, setBody] = useState(template?.body ?? '');
  const [error, setError] = useState<string>();
  const textArea = useRef<TextAreaRef>(null);
  const variables = useTemplateVariables();
  const preview = usePreview(body.trim() ? { body } : null);

  const save = useInvalidatingMutation(
    () => (template ? templatesApi.update(template.id, name.trim(), body) : templatesApi.create(name.trim(), body)),
    [[...offerKeys.templates]],
  );

  /** Insere a variável na posição do cursor. */
  const insert = (variable: string) => {
    const el = textArea.current?.resizableTextArea?.textArea;
    const token = `{${variable}}`;
    const start = el?.selectionStart ?? body.length;
    const end = el?.selectionEnd ?? body.length;
    const next = body.slice(0, start) + token + body.slice(end);
    setBody(next);
    requestAnimationFrame(() => {
      el?.focus();
      el?.setSelectionRange(start + token.length, start + token.length);
    });
  };

  const submit = () => {
    if (!name.trim()) return setError('Informe um nome para o modelo.');
    if (!body.trim()) return setError('Escreva o texto do modelo.');
    setError(undefined);
    save.mutate(undefined, {
      onSuccess: (saved) => onClose(saved),
      onError: (e) => setError(problemOf(e)?.errors ? Object.values(problemOf(e)!.errors!).join(' ') : errorMessage(e)),
    });
  };

  return (
    <Modal open title={template ? 'Editar modelo' : 'Novo modelo de mensagem'} width="min(980px, 100vw)"
      onCancel={() => onClose()} onOk={submit} okText="Salvar modelo" cancelText="Cancelar" confirmLoading={save.isPending}
      destroyOnHidden>
      {error && <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} />}
      <Row gutter={24}>
        <Col xs={24} md={13}>
          <Form layout="vertical" component="div">
            <Form.Item label="Nome" required>
              <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={60} placeholder="Ex.: Oferta relâmpago" />
            </Form.Item>
            <Form.Item label="Texto" required
              extra="Use *negrito*, _itálico_ e ~tachado~ como no WhatsApp. Linhas com variável sem valor (ex.: oferta sem cupom) são omitidas.">
              <Input.TextArea ref={textArea} value={body} onChange={(e) => setBody(e.target.value)} rows={12} maxLength={2000}
                showCount style={{ fontFamily: 'inherit' }} />
            </Form.Item>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>Clique para inserir no cursor:</Typography.Text>
            <Flex gap={6} wrap style={{ marginTop: 6 }}>
              {(variables.data ?? []).map((v) => (
                <Tooltip key={v.name} title={v.description}>
                  <Button size="small" onClick={() => insert(v.name)}>{`{${v.name}}`}</Button>
                </Tooltip>
              ))}
            </Flex>
          </Form>
        </Col>
        <Col xs={24} md={11}>
          <Typography.Text strong style={{ display: 'block', marginBottom: 8 }}>Prévia com uma oferta de exemplo</Typography.Text>
          <MessagePreview preview={preview.data} loading={preview.isFetching}
            error={preview.isError ? errorMessage(preview.error) : undefined}
            image={<div style={{ height: 140, background: 'linear-gradient(135deg,#DBEAFE,#BFDBFE)', display: 'flex',
              alignItems: 'center', justifyContent: 'center', color: '#1E3A8A', fontSize: 13 }}>Imagem da oferta</div>} />
        </Col>
      </Row>
    </Modal>
  );
}
