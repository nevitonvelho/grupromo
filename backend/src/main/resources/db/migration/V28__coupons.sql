-- Cupom de loja: uma oferta sem preço, com compra mínima e validade, usada nas mesmas campanhas.
ALTER TABLE offers
    ADD COLUMN is_coupon    boolean NOT NULL DEFAULT false,
    ADD COLUMN min_purchase numeric(12, 2) CHECK (min_purchase > 0),
    ADD COLUMN valid_until  timestamptz,
    ALTER COLUMN promo_price DROP NOT NULL,
    ADD CONSTRAINT ck_offers_price_or_coupon CHECK (is_coupon OR promo_price IS NOT NULL);
CREATE INDEX idx_offers_coupon_expiry ON offers (valid_until) WHERE is_coupon AND status = 'ACTIVE';
