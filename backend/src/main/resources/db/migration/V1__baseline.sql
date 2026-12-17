-- GRUPIX — baseline do schema.
-- Extensões usadas pelas próximas etapas:
--   pgcrypto : gen_random_uuid() para chaves primárias UUID
--   citext   : e-mails case-insensitive (Etapa 2)
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS citext;

-- Função utilitária reutilizada pelas tabelas de domínio para manter updated_at.
CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
