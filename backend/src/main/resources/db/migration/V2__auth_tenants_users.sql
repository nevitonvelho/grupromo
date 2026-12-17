-- Etapa 2 — tenants, usuários, tokens de sessão e auditoria.

CREATE TABLE tenants (
    id          uuid PRIMARY KEY,
    name        varchar(120) NOT NULL,
    status      varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE users (
    id             uuid PRIMARY KEY,
    tenant_id      uuid REFERENCES tenants (id) ON DELETE CASCADE,
    name           varchar(120) NOT NULL,
    email          citext       NOT NULL UNIQUE,
    password_hash  varchar(100) NOT NULL,
    role           varchar(20)  NOT NULL CHECK (role IN ('SUPER_ADMIN', 'TENANT_ADMIN', 'TENANT_USER')),
    status         varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    last_login_at  timestamptz,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    -- SUPER_ADMIN é o único papel sem tenant; todo usuário de cliente pertence a um tenant.
    CONSTRAINT users_role_tenant_chk CHECK ((role = 'SUPER_ADMIN') = (tenant_id IS NULL))
);
CREATE INDEX idx_users_tenant ON users (tenant_id);

-- Refresh tokens: apenas o hash SHA-256 é armazenado. family_id agrupa as rotações de uma sessão.
CREATE TABLE refresh_tokens (
    id          uuid PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id   uuid        NOT NULL,
    token_hash  varchar(64) NOT NULL UNIQUE,
    expires_at  timestamptz NOT NULL,
    revoked_at  timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE password_reset_tokens (
    id          uuid PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash  varchar(64) NOT NULL UNIQUE,
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_password_reset_user ON password_reset_tokens (user_id);

-- Auditoria: sem FKs para preservar o histórico mesmo após exclusões.
CREATE TABLE audit_logs (
    id           uuid PRIMARY KEY,
    tenant_id    uuid,
    user_id      uuid,
    action       varchar(60) NOT NULL,
    entity_type  varchar(40),
    entity_id    uuid,
    details      jsonb,
    ip           varchar(64),
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_logs_tenant_created ON audit_logs (tenant_id, created_at DESC);
