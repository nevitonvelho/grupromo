/** Limites aplicados no navegador antes do envio (o servidor valida de novo). */
export const MAX_SIDE = 2048;
export const MAX_UPLOAD_BYTES = 5 * 1024 * 1024;

/**
 * Prepara a imagem para envio: JPG e PNG dentro dos limites vão como estão; WEBP, AVIF, GIF ou
 * imagens grandes são convertidos para JPG (até 2048 px) no próprio navegador. Muitas lojas
 * servem imagens WEBP, que o WhatsApp não aceita como foto.
 */
export async function normalizeImage(file: File): Promise<{ blob: Blob; name: string }> {
  if (!file.type.startsWith('image/')) {
    throw new Error('Selecione um arquivo de imagem.');
  }
  const isNative = file.type === 'image/jpeg' || file.type === 'image/png';
  const bitmap = await createImageBitmap(file).catch(() => {
    throw new Error('Não foi possível ler esta imagem.');
  });
  try {
    const scale = Math.min(1, MAX_SIDE / Math.max(bitmap.width, bitmap.height));
    if (isNative && scale === 1 && file.size <= MAX_UPLOAD_BYTES) {
      return { blob: file, name: file.name };
    }
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(bitmap.width * scale);
    canvas.height = Math.round(bitmap.height * scale);
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Seu navegador não conseguiu processar a imagem.');
    ctx.fillStyle = '#FFFFFF'; // fundo branco para imagens com transparência
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.88));
    if (!blob) throw new Error('Não foi possível converter a imagem.');
    if (blob.size > MAX_UPLOAD_BYTES) throw new Error('A imagem continua maior que 5 MB após a conversão.');
    return { blob, name: file.name.replace(/\.[^.]+$/, '') + '.jpg' };
  } finally {
    bitmap.close();
  }
}
