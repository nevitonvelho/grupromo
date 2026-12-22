-- Promoção automática a administrador dos números usados em campanhas.
ALTER TABLE group_senders
    ADD COLUMN promote_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN promote_next_at  timestamptz;
