-- Etapa 5.1: links de convite com rotação automática de grupos ("Nome #02", "Nome #03"...).
-- Um link público (/g/{slug}) sempre leva ao grupo atual da sequência; quando ele se aproxima do
-- limite de participantes, o worker cria o próximo grupo e, no limite, troca o destino do link.

CREATE TABLE group_links (
    id               uuid          PRIMARY KEY,
    tenant_id        uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    name             varchar(80)   NOT NULL,
    slug             varchar(60)   NOT NULL,
    instance_id      uuid          REFERENCES whatsapp_instances (id) ON DELETE SET NULL,
    max_participants integer       NOT NULL,
    prepare_at       integer       NOT NULL,
    switch_at        integer       NOT NULL,
    description      varchar(2000),
    only_admins      boolean       NOT NULL DEFAULT true,
    image_id         uuid          REFERENCES media_files (id) ON DELETE SET NULL,
    extra_phones     varchar(500)  NOT NULL DEFAULT '',
    enabled          boolean       NOT NULL DEFAULT true,
    current_group_id uuid,
    next_seq         integer       NOT NULL DEFAULT 1,
    clicks           bigint        NOT NULL DEFAULT 0,
    last_error       varchar(300),
    last_error_at    timestamptz,
    checked_at       timestamptz,
    created_by       uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at       timestamptz   NOT NULL DEFAULT now(),
    updated_at       timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_group_links_slug UNIQUE (slug),
    CONSTRAINT uq_group_links_name UNIQUE (tenant_id, name),
    CONSTRAINT ck_group_links_limits CHECK (max_participants BETWEEN 10 AND 1024
        AND prepare_at >= 1 AND prepare_at < switch_at AND switch_at <= max_participants),
    CONSTRAINT ck_group_links_slug CHECK (slug ~ '^[a-z0-9][a-z0-9-]{2,59}$')
);

CREATE INDEX idx_group_links_tenant ON group_links (tenant_id, created_at DESC);
CREATE INDEX idx_group_links_due ON group_links (checked_at NULLS FIRST) WHERE enabled;

ALTER TABLE whatsapp_groups
    ADD COLUMN link_id     uuid REFERENCES group_links (id) ON DELETE SET NULL,
    ADD COLUMN link_seq    integer,
    ADD COLUMN link_state  varchar(20),
    ADD COLUMN invite_code varchar(100),
    ADD CONSTRAINT ck_whatsapp_groups_link_state CHECK (link_state IN ('PREPARED', 'CURRENT', 'FULL'));

CREATE INDEX idx_whatsapp_groups_link ON whatsapp_groups (link_id, link_seq) WHERE link_id IS NOT NULL;

ALTER TABLE group_links
    ADD CONSTRAINT fk_group_links_current FOREIGN KEY (current_group_id)
        REFERENCES whatsapp_groups (id) ON DELETE SET NULL;

-- Campanhas podem publicar em sequências inteiras: grupos novos entram automaticamente.
CREATE TABLE campaign_links (
    campaign_id uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    link_id     uuid NOT NULL REFERENCES group_links (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, link_id)
);

CREATE TRIGGER trg_group_links_updated_at BEFORE UPDATE ON group_links
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
