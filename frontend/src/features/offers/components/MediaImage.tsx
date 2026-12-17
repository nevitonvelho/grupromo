import { useEffect, useState, type CSSProperties } from 'react';
import { Skeleton } from 'antd';
import { PictureOutlined } from '@ant-design/icons';
import { offersApi } from '../api/offersApi';

/**
 * Imagem protegida: o endereço /api/v1/media exige o token de acesso, que uma tag <img> não envia.
 * Baixa pelo cliente HTTP (com o token) e exibe como objeto local; o navegador guarda em cache.
 */
export function MediaImage({ id, alt, style }: { id: string; alt: string; style?: CSSProperties }) {
  // O resultado guarda o id a que se refere: ao trocar de imagem, o anterior é ignorado.
  const [result, setResult] = useState<{ id: string; src?: string; failed?: boolean }>();

  useEffect(() => {
    let url: string | undefined;
    let cancelled = false;
    offersApi.mediaBlob(id).then(
      (blob) => {
        if (cancelled) return;
        url = URL.createObjectURL(blob);
        setResult({ id, src: url });
      },
      () => !cancelled && setResult({ id, failed: true }),
    );
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [id]);

  const current = result?.id === id ? result : undefined;
  if (current?.failed) {
    return (
      <div style={{ ...style, display: 'flex', alignItems: 'center', justifyContent: 'center', background: '#F1F5F9', color: '#94A3B8' }}>
        <PictureOutlined />
      </div>
    );
  }
  if (!current?.src) return <Skeleton.Image active style={{ ...style }} />;
  return <img src={current.src} alt={alt} style={{ objectFit: 'cover', ...style }} />;
}
