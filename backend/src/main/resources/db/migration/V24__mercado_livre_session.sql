-- Mercado Livre não tem API de afiliados: a empresa pode conectar a própria sessão do site (cookies enviados pela
-- extensão, cifrados como os demais segredos). Os cookies são maiores que as chaves das outras lojas.
ALTER TABLE store_integrations DROP CONSTRAINT store_integrations_marketplace_check;
ALTER TABLE store_integrations ADD CONSTRAINT store_integrations_marketplace_check
    CHECK (marketplace IN ('AMAZON', 'SHOPEE', 'MERCADO_LIVRE'));
ALTER TABLE store_integrations ALTER COLUMN secret_encrypted TYPE text;
