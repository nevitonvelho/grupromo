-- Credenciais de afiliado de cada empresa nas lojas (Amazon Creators API, Shopee Affiliate Open API).
-- O segredo é cifrado pela aplicação (AES-256-GCM, chave em CREDENTIALS_KEY) e nunca volta pela API.
CREATE TABLE store_integrations (
    id                 uuid PRIMARY KEY,
    tenant_id          uuid          NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    marketplace        varchar(30)   NOT NULL CHECK (marketplace IN ('AMAZON', 'SHOPEE')),
    credential_id      varchar(200)  NOT NULL,
    secret_encrypted   varchar(1024) NOT NULL,
    credential_version varchar(10),
    partner_tag        varchar(64),
    last_error         varchar(300),
    verified_at        timestamptz   NOT NULL,
    created_at         timestamptz   NOT NULL DEFAULT now(),
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, marketplace)
);
