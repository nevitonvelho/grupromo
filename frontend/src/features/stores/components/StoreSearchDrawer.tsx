import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Alert, App, Button, Drawer, Empty, Flex, Input, List, Result, Segmented, Skeleton, Space, Tag, Typography } from 'antd';
import { ShoppingOutlined } from '@ant-design/icons';
import { formatBRL } from '@/features/offers/api/offersApi';
import { errorMessage } from '@/shared/api/http';
import {
  storesApi, useStoreMutation, useStoreSearch, useStores, type ImportedOffer, type StoreId, type StoreProduct,
} from '../api/storesApi';
import { StoreLogo } from './StoreLogo';

interface Props {
  onClose: () => void;
  /** Oferta preparada, para revisão no formulário. */
  onImported: (offer: ImportedOffer) => void;
}

/** Busca produtos na Amazon e na Shopee com a conta de afiliado da empresa. */
export function StoreSearchDrawer({ onClose, onImported }: Props) {
  const { message } = App.useApp();
  const stores = useStores();
  const connected = stores.data?.filter((s) => s.connected && s.marketplace !== 'MERCADO_LIVRE') ?? [];
  const [chosen, setChosen] = useState<StoreId>();
  const store = connected.find((s) => s.marketplace === chosen) ?? connected[0];
  const [query, setQuery] = useState('');
  const search = useStoreSearch(store?.marketplace, query);
  const importing = useStoreMutation((p: StoreProduct) => storesApi.importProduct(store!.marketplace, p.key));

  const items = search.data?.pages.flatMap((p) => p.items) ?? [];
  // A loja pode repetir um produto em páginas diferentes.
  const products = [...new Map(items.map((p) => [p.key, p])).values()];

  const pick = (p: StoreProduct) => importing.mutate(p, {
    onSuccess: onImported,
    onError: (e) => void message.error(errorMessage(e)),
  });

  let content;
  if (stores.isPending) {
    content = <Skeleton active />;
  } else if (stores.isError) {
    content = <Alert type="error" showIcon message={errorMessage(stores.error)} />;
  } else if (!store) {
    content = <Result status="info" title="Nenhuma loja conectada"
      subTitle="Conecte a sua conta de afiliado da Amazon ou da Shopee para buscar produtos por aqui."
      extra={<Link to="/configuracoes?aba=lojas"><Button type="primary">Conectar uma loja</Button></Link>} />;
  } else {
    content = (
      <>
        <Flex gap={12} wrap style={{ marginBottom: 16 }}>
          {connected.length > 1 && <Segmented<StoreId> value={store.marketplace} onChange={setChosen}
            options={connected.map((s) => ({ value: s.marketplace, label: <Flex align="center" gap={8}><StoreLogo store={s.marketplace} size={16} />{s.label}</Flex> }))} />}
          <Input.Search style={{ flex: 1, minWidth: 260 }} placeholder={`Nome ou link de um produto da ${store.label}`}
            enterButton="Buscar" allowClear autoFocus maxLength={2048} loading={search.isFetching}
            onSearch={(v) => setQuery(v.trim())} />
        </Flex>
        {search.isError && <Alert type="error" showIcon message={errorMessage(search.error)} style={{ marginBottom: 16 }}
          action={<Button size="small" onClick={() => void (products.length ? search.fetchNextPage() : search.refetch())}>Tentar de novo</Button>} />}
        {!query ? <Empty description="Pesquise um produto para criar a oferta com o seu link de afiliado." />
          : search.isPending ? <Skeleton active avatar />
          : (products.length > 0 || !search.isError) && (
            <List<StoreProduct> dataSource={products} rowKey="key" locale={{ emptyText: 'Nenhum produto encontrado.' }}
              loadMore={search.hasNextPage && <Flex justify="center" style={{ marginTop: 16 }}>
                <Button loading={search.isFetchingNextPage} onClick={() => void search.fetchNextPage()}>Carregar mais</Button></Flex>}
              renderItem={(p) => <ProductItem product={p} onPick={() => pick(p)} disabled={importing.isPending}
                loading={importing.isPending && importing.variables.key === p.key} />} />
          )}
      </>
    );
  }

  return <Drawer open onClose={onClose} title="Buscar nas lojas" width="min(760px, 100vw)" destroyOnHidden>{content}</Drawer>;
}

function ProductItem({ product: p, onPick, loading, disabled }: {
  product: StoreProduct; onPick: () => void; loading: boolean; disabled: boolean;
}) {
  return (
    <List.Item actions={[
      <Button key="use" type="primary" ghost loading={loading} disabled={disabled && !loading} onClick={onPick}
        aria-label={`Criar oferta de ${p.title}`}>Criar oferta</Button>,
    ]}>
      <List.Item.Meta
        avatar={p.imageUrl
          ? <img src={p.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" style={{ width: 72, height: 72, objectFit: 'contain' }} />
          : <Flex align="center" justify="center" style={{ width: 72, height: 72, background: '#F1F5F9', borderRadius: 8 }}><ShoppingOutlined /></Flex>}
        title={<a href={p.pageUrl} target="_blank" rel="noopener noreferrer nofollow">{p.title}</a>}
        description={
          <Flex vertical gap={2}>
            <Space size={6} wrap>
              {p.originalPrice != null && <Typography.Text delete type="secondary">{formatBRL(p.originalPrice)}</Typography.Text>}
              <Typography.Text strong>{p.price != null ? formatBRL(p.price) : 'Preço não informado'}</Typography.Text>
              {p.discountPercent != null && <Tag color="blue">-{p.discountPercent}%</Tag>}
              {p.commissionPercent != null && <Tag color="green">Comissão {p.commissionPercent.toLocaleString('pt-BR')}%</Tag>}
              {!p.available && <Tag color="warning">Indisponível</Tag>}
            </Space>
            {(p.priceNote || p.seller) && <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {[p.priceNote, p.seller].filter(Boolean).join(' · ')}</Typography.Text>}
          </Flex>
        } />
    </List.Item>
  );
}
