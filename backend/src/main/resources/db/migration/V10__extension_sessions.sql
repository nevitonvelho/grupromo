-- Sessões da extensão do navegador: login com e-mail e senha gera um token opaco (guardado como hash),
-- trocado por access tokens curtos com escopo "extension" (só as rotas que a extensão usa).
CREATE TABLE extension_sessions (
    id           uuid PRIMARY KEY,
    user_id      uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    tenant_id    uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    token_hash   varchar(64)  NOT NULL UNIQUE,
    device       varchar(120) NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    last_used_at timestamptz,
    expires_at   timestamptz  NOT NULL,
    revoked_at   timestamptz
);
CREATE INDEX idx_extension_sessions_user ON extension_sessions (user_id);
