import '@testing-library/jest-dom/vitest';

// jsdom não implementa matchMedia, usado pelo Grid/breakpoints do Ant Design.
Object.defineProperty(window, 'matchMedia', {
  writable: true,
  value: (query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  }),
});

// getComputedStyle com pseudo-elementos não é suportado pelo jsdom
const originalGetComputedStyle = window.getComputedStyle;
window.getComputedStyle = (elt: Element) => originalGetComputedStyle(elt);

// jsdom não implementa ResizeObserver (usado por tabelas com rolagem do Ant Design).
if (!('ResizeObserver' in globalThis)) {
  globalThis.ResizeObserver = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
}
