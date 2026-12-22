-- Aplicar nome, descrição, foto e "só administradores" aos grupos já criados de um link:
-- o worker altera no WhatsApp, um grupo por vez, com novas tentativas.
ALTER TABLE whatsapp_groups
    ADD COLUMN pending_settings  varchar(100) NOT NULL DEFAULT '',
    ADD COLUMN settings_version  integer      NOT NULL DEFAULT 0,
    ADD COLUMN settings_attempts integer      NOT NULL DEFAULT 0,
    ADD COLUMN settings_next_at  timestamptz,
    ADD COLUMN settings_error    varchar(300);

CREATE INDEX idx_whatsapp_groups_pending ON whatsapp_groups (settings_next_at) WHERE pending_settings <> '';
