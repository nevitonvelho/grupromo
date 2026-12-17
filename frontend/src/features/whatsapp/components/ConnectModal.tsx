import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Flex, Modal, Progress, Result, Skeleton, Steps, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { useQueryClient } from '@tanstack/react-query';
import { errorMessage } from '@/shared/api/http';
import { whatsappApi, whatsappKeys, formatPhone, type WhatsAppInstance } from '../api/whatsappApi';

interface ConnectModalProps {
  /** Número a conectar; null fecha o modal. */
  instance: WhatsAppInstance | null;
  onClose: () => void;
}

/** Quantas vezes o QR Code é renovado automaticamente antes de pedir ação do usuário. */
const MAX_AUTO_REFRESH = 5;
const POLL_MS = 3000;

type Phase = 'loading' | 'qr' | 'connected' | 'expired' | 'error';

/**
 * Exibe o QR Code de conexão. O código é temporário: é renovado automaticamente ao expirar
 * e nunca fica salvo. Enquanto aberto, consulta o status para detectar a leitura.
 */
export function ConnectModal({ instance, onClose }: ConnectModalProps) {
  const client = useQueryClient();
  const close = () => {
    void client.invalidateQueries({ queryKey: whatsappKeys.all });
    onClose();
  };
  return (
    <Modal
      open={instance !== null}
      onCancel={close}
      title={instance ? `Conectar “${instance.name}”` : undefined}
      footer={null}
      width={560}
      destroyOnHidden
    >
      {/* key: cada abertura começa um fluxo novo, sem estado de conexões anteriores */}
      {instance && <ConnectFlow key={instance.id} instance={instance} onDone={close} />}
    </Modal>
  );
}

function ConnectFlow({ instance, onDone }: { instance: WhatsAppInstance; onDone: () => void }) {
  const client = useQueryClient();
  const [phase, setPhase] = useState<Phase>('loading');
  const [qrCode, setQrCode] = useState<string>();
  const [pairingCode, setPairingCode] = useState<string>();
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [ttl, setTtl] = useState(40);
  const [error, setError] = useState<string>();
  const [connected, setConnected] = useState<WhatsAppInstance>();
  const refreshCount = useRef(0);

  /** Busca um QR Code novo. Todo setState acontece nos callbacks da resposta. */
  const fetchQr = useCallback(() => {
    const id = instance.id;
    return whatsappApi
      .connect(id)
      .then(async (res) => {
        if (res.status === 'CONNECTED') {
          const current = await whatsappApi.sync(id);
          setConnected(current);
          setPhase('connected');
          return;
        }
        setQrCode(res.qrCode);
        setPairingCode(res.pairingCode);
        setTtl(res.expiresInSeconds || 40);
        setSecondsLeft(res.expiresInSeconds || 40);
        setPhase('qr');
      })
      .catch((e: unknown) => {
        setError(errorMessage(e));
        setPhase('error');
      });
  }, [instance]);

  /** Ação do usuário: mostra o carregamento e busca outro QR Code. */
  const requestQr = () => {
    setPhase('loading');
    setError(undefined);
    void fetchQr();
  };

  // Ao abrir: gera o primeiro QR Code (a fase inicial já é "loading")
  useEffect(() => {
    void fetchQr();
  }, [fetchQr]);

  // Contagem regressiva; ao expirar, renova automaticamente (até MAX_AUTO_REFRESH vezes)
  useEffect(() => {
    if (phase !== 'qr') return;
    const t = setTimeout(() => {
      if (secondsLeft > 1) {
        setSecondsLeft(secondsLeft - 1);
      } else if (refreshCount.current < MAX_AUTO_REFRESH) {
        refreshCount.current += 1;
        setPhase('loading');
        void fetchQr();
      } else {
        setPhase('expired');
      }
    }, 1000);
    return () => clearTimeout(t);
  }, [phase, secondsLeft, fetchQr]);

  // Detecta a leitura do QR Code
  useEffect(() => {
    if (phase !== 'qr' && phase !== 'loading') return;
    const timer = setInterval(async () => {
      try {
        const current = await whatsappApi.sync(instance.id);
        if (current.status === 'CONNECTED') {
          setConnected(current);
          setPhase('connected');
          void client.invalidateQueries({ queryKey: whatsappKeys.all });
        }
      } catch {
        // Falhas pontuais de consulta não interrompem a exibição do QR Code.
      }
    }, POLL_MS);
    return () => clearInterval(timer);
  }, [instance, phase, client]);

  return (
    <>
      {phase === 'connected' && (
        <Result
          status="success"
          title="WhatsApp conectado!"
          subTitle={
            connected?.phoneNumber
              ? `Número ${formatPhone(connected.phoneNumber)}${connected.profileName ? ` (${connected.profileName})` : ''} pronto para uso.`
              : 'Seu número está pronto para uso.'
          }
          extra={<Button type="primary" onClick={onDone}>Concluir</Button>}
        />
      )}

      {phase === 'error' && (
        <Result
          status="warning"
          title="Não foi possível gerar o QR Code"
          subTitle={error}
          extra={<Button type="primary" icon={<ReloadOutlined />} onClick={() => requestQr()}>Tentar novamente</Button>}
        />
      )}

      {(phase === 'qr' || phase === 'loading' || phase === 'expired') && (
        <Flex gap={24} wrap align="center" justify="center">
          <div style={{ width: 264, textAlign: 'center' }}>
            {phase === 'loading' && <Skeleton.Node active style={{ width: 264, height: 264 }} />}
            {phase === 'qr' && qrCode && (
              <img
                src={qrCode}
                alt="QR Code para conectar o WhatsApp"
                width={264}
                height={264}
                style={{ display: 'block', borderRadius: 8, border: '1px solid #E5E7EB' }}
              />
            )}
            {phase === 'expired' && (
              <Flex vertical align="center" justify="center" gap={12}
                style={{ width: 264, height: 264, border: '1px dashed #D1D5DB', borderRadius: 8 }}>
                <Typography.Text type="secondary">O QR Code expirou</Typography.Text>
                <Button type="primary" icon={<ReloadOutlined />}
                  onClick={() => { refreshCount.current = 0; requestQr(); }}>
                  Gerar novo QR Code
                </Button>
              </Flex>
            )}
            {phase === 'qr' && (
              <Progress
                percent={Math.round((secondsLeft / ttl) * 100)}
                showInfo={false}
                size="small"
                style={{ marginTop: 8 }}
              />
            )}
            {phase === 'qr' && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                Atualiza automaticamente em {secondsLeft}s
              </Typography.Text>
            )}
          </div>

          <div style={{ flex: '1 1 200px', minWidth: 200 }}>
            <Steps
              direction="vertical"
              size="small"
              current={-1}
              items={[
                { title: 'Abra o WhatsApp no celular' },
                { title: 'Toque em Configurações (ou ⋮) e depois em Aparelhos conectados' },
                { title: 'Toque em Conectar um aparelho' },
                { title: 'Aponte a câmera para o QR Code' },
              ]}
            />
            {pairingCode && phase === 'qr' && (
              <Alert type="info" showIcon style={{ marginTop: 8 }}
                message={<>Código de pareamento: <Typography.Text strong copyable>{pairingCode}</Typography.Text></>} />
            )}
            <Typography.Paragraph type="secondary" style={{ fontSize: 12, marginTop: 12, marginBottom: 0 }}>
              Esta janela detecta a conexão sozinha. O QR Code é temporário e não fica salvo.
            </Typography.Paragraph>
          </div>
        </Flex>
      )}
    </>
  );
}
