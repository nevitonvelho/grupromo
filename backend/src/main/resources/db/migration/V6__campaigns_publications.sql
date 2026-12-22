-- Etapa 5 — campanhas, publicações e tentativas de envio.

CREATE TABLE campaigns (
    id                   uuid PRIMARY KEY,
    tenant_id            uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    name                 varchar(80)   NOT NULL,
    status               varchar(20)   NOT NULL
        CHECK (status IN ('ACTIVE', 'PAUSED', 'COMPLETED', 'CANCELLED')),
    -- Motivo da pausa automática (ex.: número restringido pelo WhatsApp); nulo se pausada pelo usuário.
    pause_reason         varchar(200),
    template_id          uuid          REFERENCES message_templates (id) ON DELETE SET NULL,
    -- Texto da campanha (com variáveis), copiado do modelo e ajustável pelo usuário.
    message_body         varchar(2000) NOT NULL,
    schedule_type        varchar(20)   NOT NULL CHECK (schedule_type IN ('NOW', 'ONCE', 'RECURRING')),
    start_at             timestamptz   NOT NULL,
    repeat_every_minutes integer       CHECK (repeat_every_minutes IS NULL OR repeat_every_minutes >= 30),
    end_at               timestamptz,
    -- Janela diária permitida para envios (horário de Brasília); nulas = qualquer horário.
    window_start         time,
    window_end           time,
    -- Intervalo mínimo entre duas mensagens do mesmo número nesta campanha.
    interval_seconds     integer       NOT NULL CHECK (interval_seconds >= 1),
    next_run_at          timestamptz,
    last_run_at          timestamptz,
    run_count            integer       NOT NULL DEFAULT 0,
    created_by           uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at           timestamptz   NOT NULL DEFAULT now(),
    updated_at           timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_campaigns_recurring CHECK (schedule_type <> 'RECURRING' OR repeat_every_minutes IS NOT NULL),
    CONSTRAINT ck_campaigns_window CHECK ((window_start IS NULL) = (window_end IS NULL))
);
CREATE INDEX idx_campaigns_tenant ON campaigns (tenant_id, created_at DESC);
CREATE INDEX idx_campaigns_due ON campaigns (next_run_at) WHERE status = 'ACTIVE';

CREATE TABLE campaign_offers (
    campaign_id uuid    NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    offer_id    uuid    NOT NULL REFERENCES offers (id) ON DELETE CASCADE,
    position    integer NOT NULL,
    PRIMARY KEY (campaign_id, offer_id)
);
CREATE INDEX idx_campaign_offers_offer ON campaign_offers (offer_id);

CREATE TABLE campaign_groups (
    campaign_id uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    group_id    uuid NOT NULL REFERENCES whatsapp_groups (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, group_id)
);
CREATE INDEX idx_campaign_groups_group ON campaign_groups (group_id);

-- Números autorizados a publicar nesta campanha.
CREATE TABLE campaign_instances (
    campaign_id uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    instance_id uuid NOT NULL REFERENCES whatsapp_instances (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, instance_id)
);
CREATE INDEX idx_campaign_instances_instance ON campaign_instances (instance_id);

-- Uma publicação = uma oferta enviada a um grupo em uma execução da campanha.
-- Oferta, grupo e número podem ser excluídos depois; o histórico guarda os nomes.
CREATE TABLE publications (
    id             uuid PRIMARY KEY,
    tenant_id      uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    campaign_id    uuid          NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    run_number     integer       NOT NULL,
    seq            integer       NOT NULL,
    offer_id       uuid          REFERENCES offers (id) ON DELETE SET NULL,
    group_id       uuid          REFERENCES whatsapp_groups (id) ON DELETE SET NULL,
    instance_id    uuid          REFERENCES whatsapp_instances (id) ON DELETE SET NULL,
    offer_title    varchar(160)  NOT NULL,
    group_name     varchar(200)  NOT NULL,
    instance_name  varchar(60),
    status         varchar(20)   NOT NULL
        CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'CANCELLED')),
    due_at         timestamptz   NOT NULL,
    -- Quando foi colocada na fila do Redis (nulo = ainda não enfileirada desde o último adiamento).
    queued_at      timestamptz,
    processing_at  timestamptz,
    attempts       integer       NOT NULL DEFAULT 0,
    sent_at        timestamptz,
    error_message  varchar(300),
    wa_message_id  varchar(100),
    created_at     timestamptz   NOT NULL DEFAULT now(),
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    -- Prevenção de duplicidade: a mesma oferta não é gerada duas vezes para o mesmo grupo na mesma execução.
    CONSTRAINT uq_publications_run UNIQUE (campaign_id, run_number, offer_id, group_id)
);
CREATE INDEX idx_publications_due ON publications (due_at, seq) WHERE status = 'PENDING';
CREATE INDEX idx_publications_processing ON publications (processing_at) WHERE status = 'PROCESSING';
CREATE INDEX idx_publications_tenant_created ON publications (tenant_id, created_at DESC);
CREATE INDEX idx_publications_campaign ON publications (campaign_id, run_number, seq);
CREATE INDEX idx_publications_recent_sent ON publications (group_id, offer_id, sent_at) WHERE status = 'SENT';

CREATE TABLE publication_attempts (
    id             uuid PRIMARY KEY,
    publication_id uuid         NOT NULL REFERENCES publications (id) ON DELETE CASCADE,
    instance_id    uuid         REFERENCES whatsapp_instances (id) ON DELETE SET NULL,
    outcome        varchar(20)  NOT NULL CHECK (outcome IN ('SENT', 'RETRY', 'FAILED')),
    error_message  varchar(300),
    at             timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_publication_attempts_publication ON publication_attempts (publication_id);

CREATE TRIGGER trg_campaigns_updated_at BEFORE UPDATE ON campaigns
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_publications_updated_at BEFORE UPDATE ON publications
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
