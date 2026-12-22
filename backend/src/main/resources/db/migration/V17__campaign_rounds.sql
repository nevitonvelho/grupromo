-- Rodadas: cada execução recorrente publica até N ofertas da fila, mais as fixadas (em toda rodada).
ALTER TABLE campaigns ADD COLUMN offers_per_run integer CHECK (offers_per_run BETWEEN 1 AND 100);
UPDATE campaigns SET offers_per_run = 10 WHERE schedule_type = 'RECURRING';

CREATE TABLE campaign_pinned_offers (
    campaign_id uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    offer_id    uuid NOT NULL REFERENCES offers (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, offer_id)
);
CREATE INDEX idx_campaign_pinned_offers_offer ON campaign_pinned_offers (offer_id);

-- Reordenar a lista regrava as posições uma a uma; a unicidade só precisa valer no fim da transação.
ALTER TABLE campaign_offers DROP CONSTRAINT campaign_offers_pkey;
ALTER TABLE campaign_offers ADD PRIMARY KEY (campaign_id, offer_id) DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_publications_campaign_offer ON publications (campaign_id, offer_id);
