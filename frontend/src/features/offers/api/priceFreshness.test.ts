import { priceFreshness } from './offersApi';

describe('priceFreshness', () => {
  const now = Date.parse('2026-12-17T12:00:00Z');

  it('ignora ofertas sem produto ligado', () => {
    expect(priceFreshness({}, now)).toBeNull();
  });

  it('marca como desatualizado depois de 24 h ou quando nunca foi conferido', () => {
    expect(priceFreshness({ sourceUrl: 'https://x', priceCheckedAt: '2026-12-17T09:00:00Z' }, now))
      .toEqual({ stale: false, label: 'Preço conferido há 3 h' });
    expect(priceFreshness({ linked: true, priceCheckedAt: '2026-12-15T12:00:00Z' }, now))
      .toEqual({ stale: true, label: 'Preço conferido há 2 dias' });
    expect(priceFreshness({ linked: true }, now)).toEqual({ stale: true, label: 'Preço nunca conferido' });
  });
});
