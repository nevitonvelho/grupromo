-- Etapa 4 — grupos do WhatsApp sincronizados e a relação grupo ↔ número (GroupSender).

-- Estado da sincronização de grupos de cada número.
ALTER TABLE whatsapp_instances
    ADD COLUMN groups_sync_status     varchar(20) NOT NULL DEFAULT 'NEVER'
        CHECK (groups_sync_status IN ('NEVER', 'RUNNING', 'DONE', 'FAILED')),
    ADD COLUMN groups_sync_started_at timestamptz,
    ADD COLUMN groups_synced_at       timestamptz,
    ADD COLUMN groups_sync_error      varchar(160);

-- Um grupo do WhatsApp por empresa. O mesmo grupo (JID) pode ser alcançado por vários números
-- da empresa; essa relação fica em group_senders.
CREATE TABLE whatsapp_groups (
    id                 uuid PRIMARY KEY,
    tenant_id          uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    -- Identificador do grupo no WhatsApp (ex.: 1203630...@g.us).
    jid                varchar(80)  NOT NULL,
    name               varchar(200) NOT NULL,
    participants_count integer,
    -- Somente administradores podem enviar mensagens no grupo.
    announce           boolean      NOT NULL DEFAULT false,
    -- Liberado pelo cliente para receber publicações (opt-in explícito).
    active             boolean      NOT NULL DEFAULT false,
    favorite           boolean      NOT NULL DEFAULT false,
    last_synced_at     timestamptz,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_whatsapp_groups_tenant_jid UNIQUE (tenant_id, jid)
);
CREATE INDEX idx_whatsapp_groups_tenant_name ON whatsapp_groups (tenant_id, lower(name));

-- Números que participam de cada grupo e se podem publicar nele.
CREATE TABLE group_senders (
    id           uuid PRIMARY KEY,
    tenant_id    uuid        NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    group_id     uuid        NOT NULL REFERENCES whatsapp_groups (id) ON DELETE CASCADE,
    instance_id  uuid        NOT NULL REFERENCES whatsapp_instances (id) ON DELETE CASCADE,
    -- Papel do número no grupo, conforme a última sincronização.
    role         varchar(20) NOT NULL CHECK (role IN ('MEMBER', 'ADMIN', 'SUPERADMIN')),
    -- ACTIVE: o número participa do grupo; REMOVED: saiu ou foi removido.
    status       varchar(20) NOT NULL CHECK (status IN ('ACTIVE', 'REMOVED')),
    -- 1 = número principal; valores maiores = alternativos, em ordem de preferência.
    priority     integer     NOT NULL DEFAULT 1 CHECK (priority >= 1),
    last_seen_at timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_group_senders_group_instance UNIQUE (group_id, instance_id)
);
CREATE INDEX idx_group_senders_instance ON group_senders (instance_id);
CREATE INDEX idx_group_senders_tenant ON group_senders (tenant_id);

CREATE TRIGGER trg_whatsapp_groups_updated_at BEFORE UPDATE ON whatsapp_groups
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_group_senders_updated_at BEFORE UPDATE ON group_senders
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
