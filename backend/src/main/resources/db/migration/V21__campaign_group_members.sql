-- Verificação contínua dos números das campanhas nos grupos: quem falta é adicionado e depois promovido.
ALTER TABLE whatsapp_groups
    -- Próxima conferência de participantes no WhatsApp; nulo = assim que possível.
    ADD COLUMN members_check_at timestamptz;

-- Tentativas de colocar um número da empresa em um grupo.
CREATE TABLE group_join_attempts (
    group_id    uuid        NOT NULL REFERENCES whatsapp_groups (id) ON DELETE CASCADE,
    instance_id uuid        NOT NULL REFERENCES whatsapp_instances (id) ON DELETE CASCADE,
    attempts    integer     NOT NULL DEFAULT 0,
    next_at     timestamptz NOT NULL,
    PRIMARY KEY (group_id, instance_id)
);
CREATE INDEX idx_group_join_attempts_instance ON group_join_attempts (instance_id);
