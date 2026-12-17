import { Fragment, type ReactNode } from 'react';

const TOKEN = /(\*[^*\n]+\*|_[^_\n]+_|~[^~\n]+~|```[^`]+```|https?:\/\/[^\s]+)/g;

function format(text: string, key: string): ReactNode[] {
  const parts = text.split(TOKEN);
  return parts.map((part, i) => {
    const k = `${key}-${i}`;
    if (!part) return null;
    if (/^https?:\/\//.test(part)) {
      return <a key={k} href={part} target="_blank" rel="noopener noreferrer nofollow" style={{ color: '#027EB5', wordBreak: 'break-all' }}>{part}</a>;
    }
    if (part.length > 2 && part.startsWith('*') && part.endsWith('*')) return <strong key={k}>{format(part.slice(1, -1), k)}</strong>;
    if (part.length > 2 && part.startsWith('_') && part.endsWith('_')) return <em key={k}>{format(part.slice(1, -1), k)}</em>;
    if (part.length > 2 && part.startsWith('~') && part.endsWith('~')) return <s key={k}>{format(part.slice(1, -1), k)}</s>;
    if (part.startsWith('```') && part.endsWith('```') && part.length > 6) {
      return <code key={k} style={{ fontFamily: 'monospace' }}>{part.slice(3, -3)}</code>;
    }
    return <Fragment key={k}>{part}</Fragment>;
  });
}

/**
 * Exibe o texto como o WhatsApp mostra: *negrito*, _itálico_, ~tachado~ e links.
 * Monta elementos React (sem HTML injetado), então o texto do usuário nunca vira código.
 */
export function WhatsAppText({ text }: { text: string }) {
  const lines = text.split('\n');
  return (
    <>
      {lines.map((line, i) => (
        <Fragment key={i}>
          {format(line, String(i))}
          {i < lines.length - 1 && <br />}
        </Fragment>
      ))}
    </>
  );
}
