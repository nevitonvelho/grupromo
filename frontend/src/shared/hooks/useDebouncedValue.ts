import { useEffect, useState } from 'react';

/** Devolve o valor depois que ele para de mudar por {@code delay} ms (comparação por conteúdo). */
export function useDebouncedValue<T>(value: T, delay: number): T {
  const serialized = JSON.stringify(value);
  const [state, setState] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setState(JSON.parse(serialized) as T), delay);
    return () => clearTimeout(t);
  }, [serialized, delay]);
  return state;
}
