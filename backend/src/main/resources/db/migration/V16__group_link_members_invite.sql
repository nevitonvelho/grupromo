-- Qualquer participante pode adicionar pessoas e compartilhar o convite. Links existentes continuam como estavam.
ALTER TABLE group_links ADD COLUMN members_invite boolean NOT NULL DEFAULT false;
