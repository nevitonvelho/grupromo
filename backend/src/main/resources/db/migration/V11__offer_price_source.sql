-- Produto de origem da oferta (para conferir o preço pela extensão) e data da última conferência.
ALTER TABLE offers
    ADD COLUMN source_key       varchar(80),
    ADD COLUMN source_url       varchar(2048),
    ADD COLUMN price_checked_at timestamptz;
CREATE INDEX idx_offers_source ON offers (tenant_id, source_key) WHERE source_key IS NOT NULL;
CREATE INDEX idx_offers_price_check ON offers (tenant_id, price_checked_at NULLS FIRST)
    WHERE source_url IS NOT NULL AND status = 'ACTIVE';
