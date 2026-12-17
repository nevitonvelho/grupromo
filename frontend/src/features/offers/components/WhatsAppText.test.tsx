import { render } from '@testing-library/react';
import { WhatsAppText } from './WhatsAppText';

describe('WhatsAppText', () => {
  it('aplica a formatação do WhatsApp e transforma links em âncoras seguras', () => {
    const { container } = render(<WhatsAppText text={'*Fone* por ~R$ 300~ _hoje_\nhttps://loja.com/p?a=1'} />);
    expect(container.querySelector('strong')?.textContent).toBe('Fone');
    expect(container.querySelector('s')?.textContent).toBe('R$ 300');
    expect(container.querySelector('em')?.textContent).toBe('hoje');
    const link = container.querySelector('a')!;
    expect(link.getAttribute('href')).toBe('https://loja.com/p?a=1');
    expect(link.getAttribute('rel')).toContain('noopener');
    expect(container.querySelectorAll('br')).toHaveLength(1);
  });

  it('nunca interpreta o texto como HTML', () => {
    const { container } = render(<WhatsAppText text={'<img src=x onerror=alert(1)> javascript:alert(1)'} />);
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('a')).toBeNull();
    expect(container.textContent).toContain('<img src=x onerror=alert(1)>');
  });
});
