# API do GRUPIX

## Convenções

- Base: `/api/v1`. Versões futuras incompatíveis usarão `/api/v2`.
- JSON em UTF-8; datas em ISO-8601 UTC (`2026-12-17T21:24:15Z`).
- Autenticação (a partir da Etapa 2): `Authorization: Bearer <access token>`.
- O tenant é **sempre** derivado do token. Nenhum endpoint aceita `tenantId` do cliente.
- Toda resposta inclui `X-Request-Id` (pode ser enviado pelo cliente: 8–64 caracteres
  `[A-Za-z0-9._-]`). Use-o ao reportar problemas — ele aparece nos logs.

## Erros (RFC 9457 — `application/problem+json`)

```json
{
  "type": "https://grupix.app/problems/validation-error",
  "title": "Bad Request",
  "status": 400,
  "detail": "Um ou mais campos são inválidos.",
  "errors": { "title": "não deve estar em branco" }
}
```

| Status | `type` | Quando |
|---|---|---|
| 400 | `validation-error` | Campos inválidos (`errors` traz o detalhe por campo) |
| 401 | `unauthorized` | Sem token ou token inválido/expirado |
| 403 | `forbidden` | Sem permissão para a operação |
| 404 | — | Recurso inexistente **ou de outro tenant** |
| 409/422 | código de negócio | Regra de negócio violada (`code` estável) |
| 500 | `internal-error` | Erro inesperado (sem detalhes internos) |

## Swagger / OpenAPI

- Perfil `dev`: sempre habilitado — <http://localhost:8081/swagger-ui.html>,
  especificação em `/v3/api-docs`.
- Perfil `prod`: desabilitado por padrão (`SWAGGER_ENABLED=false`).

## Autenticação

`Authorization: Bearer <accessToken>` (JWT de 15 min). O refresh token fica no cookie HttpOnly
`grupix_rt` (`Path=/api/v1/auth`); o frontend nunca o lê. O tenant é sempre o do token.

## Endpoints disponíveis

| Método | Caminho | Acesso | Descrição |
|---|---|---|---|
| GET | `/api/v1/system/status` | pública | Situação de banco, Redis e Evolution. Cache de 10 s. |
| POST | `/api/v1/auth/register` | pública | Cria empresa + administrador; devolve sessão e cookie |
| POST | `/api/v1/auth/login` | pública | Entrar (rate limit por IP e e-mail) |
| POST | `/api/v1/auth/refresh` | cookie | Renova o access token e rotaciona o cookie |
| POST | `/api/v1/auth/logout` | cookie | Encerra a sessão atual |
| POST | `/api/v1/auth/forgot-password` | pública | Sempre 202; envia link se o e-mail existir |
| POST | `/api/v1/auth/reset-password` | pública | Nova senha com o token do e-mail; encerra sessões |
| PUT | `/api/v1/auth/password` | autenticado | Troca de senha; encerra as outras sessões |
| GET / PUT | `/api/v1/me` | autenticado | Dados do usuário / alterar nome |
| GET / POST | `/api/v1/users` | TENANT_ADMIN | Usuários da empresa |
| PUT / DELETE | `/api/v1/users/{id}` | TENANT_ADMIN | Alterar nome, perfil, situação / excluir |
| GET / POST | `/api/v1/whatsapp/instances` | usuário de empresa | Números / adicionar |
| GET / PUT / DELETE | `/api/v1/whatsapp/instances/{id}` | usuário de empresa | Detalhe / renomear / excluir |
| GET | `/api/v1/groups` | usuário de empresa | Grupos paginados (`search`, `instanceId`, `favorite`, `active`, `page`, `size` ≤ 100); favoritos primeiro, depois por nome |
| PATCH | `/api/v1/groups/{id}` | usuário de empresa | `{active?, favorite?}`; ativar grupo sem número apto → 409 `group-not-sendable` |
| PATCH | `/api/v1/groups` | usuário de empresa | Em lote: `{ids (≤ 500), active?, favorite?}` → `{updated, skipped}` |
| GET | `/api/v1/groups/sync` | usuário de empresa | Situação da busca de grupos por número + totais |
| GET | `/api/v1/offers` | usuário de empresa | Ofertas paginadas (`search` em título/cupom/categoria, `marketplace`, `status`, `category`) |
| POST | `/api/v1/offers` | usuário de empresa | Cadastra; loja detectada pelo link se omitida (`invalid-price`, `invalid-url` → 422) |
| GET / PUT / DELETE | `/api/v1/offers/{id}` | usuário de empresa | Detalhe / editar / excluir |
| POST | `/api/v1/offers/{id}/duplicate` | usuário de empresa | Cópia com o título "(cópia)" e a mesma imagem |
| GET | `/api/v1/offers/marketplaces`, `/api/v1/offers/categories` | usuário de empresa | Lojas / categorias já usadas |
| POST | `/api/v1/media` | usuário de empresa | `multipart` campo `file`: JPG/PNG ≤ 5 MB (`invalid-image` 422, `image-too-large` 413) |
| GET | `/api/v1/media/{id}` | usuário de empresa | Conteúdo da imagem (somente da própria empresa) |
| GET / POST | `/api/v1/templates` | usuário de empresa | Modelos (a empresa recebe o "Padrão" no primeiro acesso) / criar (`unknown-variable` 422) |
| PUT / DELETE | `/api/v1/templates/{id}` | usuário de empresa | Editar / excluir (o padrão não pode ser excluído: `default-template` 409) |
| POST | `/api/v1/templates/{id}/default` | usuário de empresa | Torna o modelo padrão |
| GET | `/api/v1/templates/variables` | usuário de empresa | Variáveis disponíveis |
| POST | `/api/v1/templates/preview` | usuário de empresa | Texto final: `{body?|templateId?, offerId?|offer?}` → `{text, length, limit, exceedsLimit, unknownVariables}` |
| POST | `/api/v1/groups/sync[?instanceId=]` | usuário de empresa | 202; busca os grupos em segundo plano (`no-connected-instance`, `instance-not-connected` → 409) |
| POST | `/api/v1/whatsapp/instances/{id}/connect` | usuário de empresa | QR Code (`no-store`) ou "já conectado" |
| POST | `/api/v1/whatsapp/instances/{id}/sync` | usuário de empresa | Atualiza o status consultando a Evolution |
| POST | `/api/v1/whatsapp/instances/{id}/disconnect` | usuário de empresa | Desconecta o número |
| POST | `/webhooks/evolution/{id}` | segredo do número | Somente rede interna (Evolution → backend) |
| GET | `/actuator/health/liveness` · `/readiness` | rede interna | Probes |

Códigos de erro (`code`) relevantes: `email-in-use`, `invalid-credentials`, `user-disabled`,
`tenant-suspended`, `rate-limited`, `invalid-reset-token`, `wrong-password`, `tenant-required`,
`not-found`, `instance-name-in-use`, `instance-limit`, `whatsapp-unavailable` (502), `session-expired`,
`cannot-delete-self`, `cannot-demote-self`, `last-admin`, `invalid-role`.
