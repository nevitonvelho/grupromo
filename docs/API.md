# API do Grupromo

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

### Extensão do navegador

`POST /api/v1/extension/login` (`{email, password, device}`) devolve um token opaco `gpxe_…`. A
extensão troca esse token em `POST /api/v1/extension/token` (`{token}` no corpo) por um access token
de 15 min com o claim `scp=extension`. Esse token só acessa: `GET /me`, `GET/POST /offers`,
`GET /offers/categories`, `GET /offers/by-source?key=`, `GET /offers/price-check?olderThanHours=&limit=`,
`POST /offers/{id}/price` (`{available, promoPrice, originalPrice, reactivate, sourceKey, sourceUrl}`), `GET /integrations/{loja}/products`, `PUT /integrations/MERCADO_LIVRE` (administrador), `POST /media`, `GET /media/{id}`, `GET /campaigns` e
`POST /campaigns/{id}/offers`; qualquer outra rota responde 403. `POST /api/v1/extension/logout`
(`{token}`) desconecta. No painel: `GET /api/v1/extension/sessions` e
`DELETE /api/v1/extension/sessions/{id}`. Token inválido ou revogado → 401 `extension-session-expired`.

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
| GET / PUT | `/api/v1/settings` | usuário de empresa / TENANT_ADMIN | `{imageFormat}`: `SQUARE_FIT` (padrão), `SQUARE_CROP` ou `ORIGINAL`; vale para os próximos envios |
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
| POST / PUT | `/api/v1/coupons`, `/api/v1/coupons/{id}` | usuário de empresa | Cupom da loja: `title` (o desconto), `coupon` (código, opcional), `productUrl`, `marketplace`, `minPurchase`, `validUntil`, `description`, `imageId`, `status`. Validade passada com cupom ativo → `coupon-expired` 422. Listar: `GET /offers?coupons=true` (sem o parâmetro, só produtos); detalhe, duplicar e excluir são os de `/offers` |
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
| GET | `/api/v1/campaigns` | usuário de empresa | Campanhas (`view=ALL|SCHEDULED`, `status`, `search`, `page`, `size`) com totais de publicações |
| GET | `/api/v1/campaigns/limits` | usuário de empresa | Limites anti-spam vigentes |
| POST | `/api/v1/campaigns` | usuário de empresa | Cria (`group-inactive`, `group-without-sender`, `offer-inactive`, `instance-restricted`, `unknown-variable`, `message-too-long`, `invalid-schedule`, `invalid-window`, `interval-too-short` → 422). Com `draft: true`, salva como rascunho (`DRAFT`): só o nome é obrigatório e nada é publicado; o PUT com `draft: false` publica e exige oferta (`offers-required` 422). Recorrentes publicam em rodadas: `offersPerRun` (1–100, padrão 10) ofertas no total, com até `pinnedPerRun` (padrão 2) das `pinnedOfferIds` em rodízio a cada `pinnedEveryRuns` rodadas (padrão 1); `repeatEveryMinutes` conta do fim da rodada. `mixOffers` (padrão `true`): envia sortido Clonagem: `scheduleType: CLONE` com `sourceGroupIds` (até 50) e `offersPerRun` como máximo por hora, sem `offerIds`; `sources-required`, `source-is-target`, `source-unreachable`, `store-not-connected` → 422 |
| GET / PUT | `/api/v1/campaigns/{id}` | usuário de empresa | Detalhe / editar enquanto houver próxima execução (senão, `campaign-not-editable` 409). Já iniciada: com o mesmo `startAt`, mantém o ritmo; pendentes de ofertas/grupos retirados são canceladas |
| DELETE | `/api/v1/campaigns/{id}` | usuário de empresa | Exclui um rascunho (`invalid-campaign-state` 409 se já publicada) |
| POST | `/api/v1/campaigns/{id}/offers` | usuário de empresa / extensão | `{offerId}`: inclui oferta em campanha ativa/pausada com próxima execução (vale a partir dela; não duplica). `invalid-campaign-state` 409, `offer-inactive` 422 |
| POST | `/api/v1/campaigns/{id}/pause` · `/resume` · `/cancel` | usuário de empresa | `invalid-campaign-state` 409; retomar com número restringido → `instance-restricted` 409 |
| GET | `/api/v1/publications` | usuário de empresa | Histórico, do mais recente ao mais antigo (`campaignId`, `status`, `instanceId`, `groupId`, `search` = oferta, `from`, `to`, `page`, `size`), com `counts` por situação |
| POST | `/api/v1/publications/{id}/cancel` | usuário de empresa | Cancela publicação aguardando envio (`publication-not-pending` 409) |
| GET | `/api/v1/reports/publications` | usuário de empresa | Relatório (`from`, `to` em AAAA-MM-DD, inclusivos, até 366 dias; `campaignId`, `instanceId`, `groupId`): totais, período anterior, por dia, hora, campanha, grupo, número, oferta e motivos. `invalid-period` 422 |
| GET | `/api/v1/reports/groups` | usuário de empresa | Participantes por dia dos grupos ativos (`from`, `to`): soma, cada grupo, saldo do período e ofertas enviadas. `members` nulo antes do primeiro registro; `since` = início do histórico |
| GET | `/api/v1/reports/capacity` | usuário de empresa | Capacidade dos números: uso de hoje e da hora, pico dos últimos 7 dias, números necessários e recomendados (com 1 de reserva), grupos que ainda cabem e grupos sem número reserva |
| GET | `/api/v1/group-links` | usuário de empresa | Links de grupos com grupo atual e ocupação |
| POST | `/api/v1/group-links` | usuário de empresa | Cria o link e o 1º grupo (`participants-required`, `not-group-admin`, `invalid-limits` → 422; `slug-in-use`, `link-name-in-use` → 409; `group-link-failed` → 502) |
| GET / PUT / DELETE | `/api/v1/group-links/{id}` | usuário de empresa | Detalhe com os grupos da sequência / editar (vale para os próximos grupos; `applyToExisting: [NAME, DESCRIPTION, PICTURE, ONLY_ADMINS, ONLY_ADMINS_EDIT, MEMBERS_INVITE]` aplica também aos existentes, em segundo plano: `pendingSettings`/`settingsError` em cada grupo) / excluir (grupos permanecem) |
| PATCH | `/api/v1/group-links/{id}` | usuário de empresa | `{enabled}` |
| GET | `/g/{slug}` | pública | 302 para o convite do grupo atual; 404 (HTML) se pausado/inexistente |
| GET | `/api/v1/integrations` | usuário de empresa | Lojas com integração (`AMAZON`, `SHOPEE`, `MERCADO_LIVRE`) e situação da conexão. O segredo nunca é devolvido; `credentialId`, só para administradores |
| PUT | `/api/v1/integrations/{loja}` | administrador | `{credentialId, secret?, credentialVersion?, partnerTag?}`: testa na loja e só então salva. `secret` vazio mantém o salvo, se o `credentialId` não mudou (senão, `secret-required` 422). Versão e tag só na Amazon. `MERCADO_LIVRE`: `credentialId` fixo `sessao` e os cookies do login em `secret`, enviados pela extensão; `sample-offer-required` 422 se não há oferta do Mercado Livre para o teste |
| POST | `/api/v1/integrations/{loja}/test` | administrador | Testa de novo as credenciais salvas |
| DELETE | `/api/v1/integrations/{loja}` | administrador | Desconecta e apaga as credenciais; as ofertas continuam |
| GET | `/api/v1/integrations/{loja}/products` | usuário de empresa | Busca (`q` = palavras ou link completo do produto, `page` 1–10) |
| POST | `/api/v1/integrations/{loja}/products/import` | usuário de empresa | `{key}` → dados para o formulário de oferta, com o link de afiliado e a foto já salva. Não cadastra a oferta |
| POST | `/api/v1/offers/{id}/store-check` | usuário de empresa | Confere agora na loja (Amazon, Shopee, Mercado Livre; com link `meli.la`, sem conta conectada): atualiza o preço, desativa com `unavailableReason` ou reativa se o produto voltou. `store-check-unsupported` 422. `GET /offers?unavailable=true` lista as que saíram das campanhas |
| GET | `/api/v1/offers/ids` | usuário de empresa | IDs de todas as ofertas de um filtro (mesmos filtros da lista, até 2000) |
| POST | `/api/v1/offers/bulk-delete` | usuário de empresa | `{ids}` (1 a 2000) → `{deleted}`. Também saem das campanhas; o histórico continua |
| POST | `/webhooks/evolution/{id}` | segredo do número | Somente rede interna (Evolution → backend) |
| GET | `/actuator/health/liveness` · `/readiness` | rede interna | Probes |

Códigos de erro (`code`) relevantes: `email-in-use`, `invalid-credentials`, `user-disabled`,
`tenant-suspended`, `rate-limited`, `invalid-reset-token`, `wrong-password`, `tenant-required`,
`not-found`, `instance-name-in-use`, `instance-limit`, `whatsapp-unavailable` (502), `session-expired`,
`cannot-delete-self`, `cannot-demote-self`, `last-admin`, `invalid-role`.

Lojas: `store-not-connected` e `store-reconnect` (409), `store-credentials` (422, a loja recusou a conta),
`store-throttled` (429, limite da loja), `store-unavailable` (502), `invalid-product-link` (422), `product-not-found` (404).
