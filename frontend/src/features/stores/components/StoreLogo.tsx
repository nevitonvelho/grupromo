import amazon from '../assets/amazon.svg';
import shopee from '../assets/shopee.svg';
import type { StoreId } from '../api/storesApi';

const LOGOS: Record<StoreId, string> = { AMAZON: amazon, SHOPEE: shopee };

/** Decorativo: o nome da loja sempre aparece ao lado. */
export function StoreLogo({ store, size = 20 }: { store: StoreId; size?: number }) {
  return <img src={LOGOS[store]} alt="" width={size} height={size} style={{ display: 'block', flex: 'none' }} />;
}
