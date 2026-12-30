-- Página do produto clonado: no Mercado Livre o link da empresa é gerado a partir dela, na hora do envio.
ALTER TABLE publications ADD COLUMN product_url varchar(2048);
