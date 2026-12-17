import { NAV_ITEMS, findNavItemByPath } from './navigation';

describe('navigation', () => {
  it('possui chaves e caminhos únicos', () => {
    expect(new Set(NAV_ITEMS.map((i) => i.key)).size).toBe(NAV_ITEMS.length);
    expect(new Set(NAV_ITEMS.map((i) => i.path)).size).toBe(NAV_ITEMS.length);
  });

  it('resolve o item ativo pelo caminho, incluindo subrotas', () => {
    expect(findNavItemByPath('/')?.key).toBe('overview');
    expect(findNavItemByPath('/ofertas')?.key).toBe('offers');
    expect(findNavItemByPath('/ofertas/123')?.key).toBe('offers');
    expect(findNavItemByPath('/inexistente')).toBeUndefined();
  });
});
