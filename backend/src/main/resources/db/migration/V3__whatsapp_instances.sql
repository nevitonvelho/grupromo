-- Etapa 3 — números de WhatsApp (instâncias da Evolution API) por tenant.

CREATE TABLE whatsapp_instances (
    id                   uuid PRIMARY KEY,
    tenant_id            uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    display_name         varchar(60)  NOT NULL,
    -- Nome técnico na Evolution API (gx-<uuid>), nunca exibido ao cliente.
    evolution_name       varchar(80)  NOT NULL UNIQUE,
    -- Hash SHA-256 do segredo enviado pela Evolution no header dos webhooks desta instância.
    webhook_secret_hash  varchar(64)  NOT NULL,
    status               varchar(20)  NOT NULL
        CHECK (status IN ('PENDING', 'CONNECTING', 'CONNECTED', 'DISCONNECTED', 'RESTRICTED')),
    status_reason        varchar(160),
    phone_number         varchar(30),
    profile_name         varchar(120),
    connected_at         timestamptz,
    last_status_at       timestamptz,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_whatsapp_instances_tenant_name UNIQUE (tenant_id, display_name)
);
CREATE INDEX idx_whatsapp_instances_tenant ON whatsapp_instances (tenant_id);
