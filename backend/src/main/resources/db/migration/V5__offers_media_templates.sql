-- Etapa 4 — imagens, ofertas e modelos de mensagem.

-- Arquivos enviados pelos clientes. O conteúdo fica no armazenamento (disco do servidor);
-- aqui só os metadados. storage_key é gerada pelo sistema, nunca vem do cliente.
CREATE TABLE media_files (
    id           uuid PRIMARY KEY,
    tenant_id    uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    storage_key  varchar(200) NOT NULL UNIQUE,
    content_type varchar(40)  NOT NULL CHECK (content_type IN ('image/jpeg', 'image/png')),
    size_bytes   integer      NOT NULL CHECK (size_bytes > 0),
    width        integer      NOT NULL,
    height       integer      NOT NULL,
    created_by   uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at   timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_media_files_tenant ON media_files (tenant_id);
CREATE INDEX idx_media_files_created ON media_files (created_at);

CREATE TABLE offers (
    id             uuid PRIMARY KEY,
    tenant_id      uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    title          varchar(160)  NOT NULL,
    description    varchar(2000),
    original_price numeric(12, 2) CHECK (original_price > 0),
    promo_price    numeric(12, 2) NOT NULL CHECK (promo_price > 0),
    coupon         varchar(60),
    product_url    varchar(2048) NOT NULL,
    marketplace    varchar(30)   NOT NULL,
    category       varchar(60),
    image_id       uuid          REFERENCES media_files (id) ON DELETE SET NULL,
    status         varchar(20)   NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_by     uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at     timestamptz   NOT NULL DEFAULT now(),
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_offers_promo_below_original CHECK (original_price IS NULL OR promo_price < original_price)
);
CREATE INDEX idx_offers_tenant_created ON offers (tenant_id, created_at DESC);
CREATE INDEX idx_offers_image ON offers (image_id);

CREATE TABLE message_templates (
    id         uuid PRIMARY KEY,
    tenant_id  uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    name       varchar(60)   NOT NULL,
    body       varchar(2000) NOT NULL,
    is_default boolean       NOT NULL DEFAULT false,
    created_at timestamptz   NOT NULL DEFAULT now(),
    updated_at timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_message_templates_tenant_name UNIQUE (tenant_id, name)
);
-- No máximo um modelo padrão por empresa.
CREATE UNIQUE INDEX uq_message_templates_default ON message_templates (tenant_id) WHERE is_default;

CREATE TRIGGER trg_offers_updated_at BEFORE UPDATE ON offers
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_message_templates_updated_at BEFORE UPDATE ON message_templates
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
