-- Clonagem: campanha que acompanha grupos (fontes) e republica os produtos com o link de afiliado da empresa.
-- Nada das mensagens é guardado além do link da loja, e só até descobrir o produto.
ALTER TABLE campaigns DROP CONSTRAINT campaigns_schedule_type_check;
ALTER TABLE campaigns ADD CONSTRAINT campaigns_schedule_type_check
    CHECK (schedule_type IN ('NOW', 'ONCE', 'RECURRING', 'CLONE'));

CREATE TABLE campaign_sources (
    campaign_id uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    group_id    uuid NOT NULL REFERENCES whatsapp_groups (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, group_id)
);
CREATE INDEX idx_campaign_sources_group ON campaign_sources (group_id);

CREATE TABLE clone_links (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_id uuid          NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    link        varchar(1000) NOT NULL,
    next_at     timestamptz   NOT NULL DEFAULT now(),
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_clone_links UNIQUE (campaign_id, link)
);
CREATE INDEX idx_clone_links_next ON clone_links (next_at);

-- Publicação sem oferta no cadastro: o produto é buscado na loja na hora do envio.
ALTER TABLE publications ADD COLUMN product_key varchar(80);
CREATE INDEX idx_publications_product ON publications (group_id, product_key, created_at) WHERE product_key IS NOT NULL;

-- Só os números que acompanham grupos recebem as mensagens da Evolution.
ALTER TABLE whatsapp_instances ADD COLUMN listens_messages boolean NOT NULL DEFAULT false;
