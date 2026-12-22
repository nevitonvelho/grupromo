# Arquitetura do Grupromo

Este documento descreve a arquitetura proposta, as decisões técnicas e os riscos.
O progresso de implementação fica em [`DEVELOPMENT.md`](../DEVELOPMENT.md).

## 1. Visão geral

```mermaid
flowchart LR
    user([Cliente no navegador])
    proxy[Proxy reverso HTTPS<br/>Caddy / Traefik / Nginx<br/><i>produção</i>]

    subgraph docker["Rede interna Docker (grupix-internal)"]
        fe["frontend<br/>nginx + SPA React<br/>:8080"]
        be["backend<br/>Spring Boot API<br/>:8080"]
        wk["worker<br/>Spring Boot (perfil worker)<br/><i>Etapa 5</i>"]
        pg[("PostgreSQL 17<br/>db grupix + db evolution")]
        rd[("Redis 7<br/>filas, locks, rate limit")]
        evo["Evolution API v2<br/>:8080"]
    end

    wa[(WhatsApp)]

    user -->|HTTPS| proxy --> fe
    fe -->|/api/*| be
    be --> pg
    be --> rd
    be -->|REST + apikey| evo
    evo -->|webhooks| be
    wk --> rd
    wk --> pg
    wk -->|envio| evo
    evo --> pg
    evo --> rd
    evo <--> wa
```

- **Somente o frontend publica porta no host.** O nginx do frontend serve a SPA e encaminha
  `/api/*` ao backend. Backend, banco, Redis e Evolution só existem na rede interna.
- **A Evolution API nunca é acessada pelo navegador.** O frontend só fala com o backend;
  a API key da Evolution vive apenas no backend.
- **Webhooks da Evolution chegam pela rede interna** (`http://backend:8080/...`), sem exposição pública.

## 2. Stack

| Camada | Tecnologias |
|---|---|
| Frontend | Vite, React 19, TypeScript, Ant Design 6, React Router 7, TanStack Query 5, Zustand 5, Axios, React Hook Form, Zod 4, Recharts 3, Vitest |
| Backend | Java 21, Spring Boot 3.5 (Web, Security, Data JPA, Validation, Actuator, Data Redis), Flyway, PostgreSQL, springdoc-openapi, Testcontainers |
| Infra | Docker Compose, PostgreSQL 17, Redis 7.4, Evolution API v2.3, nginx (unprivileged) |

## 3. Estrutura de diretórios

```
grupix/
├── docker-compose.yml          # stack completa (docker compose up -d --build)
├── docker-compose.dev.yml      # overlay dev: expõe infra em 127.0.0.1
├── .env.example
├── README.md · DEVELOPMENT.md
├── docs/                       # arquitetura, docker, API, Evolution
├── infrastructure/
│   └── postgres/init/          # cria o banco isolado da Evolution API
├── backend/
│   ├── Dockerfile · pom.xml
│   └── src/main/java/com/grupix/
│       ├── GrupixApplication.java
│       ├── config/             # Security, CORS, OpenAPI (transversal)
│       ├── shared/             # erros (ProblemDetail), web (RequestId), tenancy (Etapa 2)
│       ├── integration/
│       │   ├── evolution/      # EvolutionApiClient + DTOs + webhooks (anti-corrupção)
│       │   └── payment/        # PaymentGateway (porta) + adaptadores (Etapa 6)
│       ├── system/             # status da plataforma
│       ├── auth/  tenant/  user/            (Etapa 2)
│       ├── whatsapp/                        (Etapa 3)
│       ├── group/  offer/  template/        (Etapa 4)
│       ├── campaign/  publication/          (Etapa 5)
│       ├── billing/  report/                (Etapa 6)
│       └── admin/  audit/                   (Etapa 7)
│   └── src/main/resources/db/migration/     # Flyway V{n}__*.sql
└── frontend/
    ├── Dockerfile · nginx/default.conf
    └── src/
        ├── app/                # providers, tema, router, queryClient
        ├── layouts/            # AppLayout (sidebar + topo), AuthLayout (Etapa 2)
        ├── features/<módulo>/  # api/ (hooks TanStack Query), components/, pages
        ├── shared/             # http, componentes e configuração compartilhados
        ├── store/              # Zustand (estado de UI e sessão)
        └── pages/              # páginas genéricas (404, módulo pendente)
```

**Organização do backend:** pacote por módulo de domínio; dentro de cada módulo, camadas
`controller` → `service` → `repository`/`entity`, com `dto` para entrada/saída. Entidades JPA
nunca são serializadas diretamente nas respostas.

## 4. Decisões técnicas

Cada decisão lista as alternativas consideradas e a escolha recomendada.

### D1. Multi-tenancy — banco compartilhado, coluna `tenant_id`  ✅ decidido
- *Alternativas:* banco por tenant; schema por tenant; tabela compartilhada com `tenant_id`.
- *Escolha:* **tabela compartilhada com `tenant_id`**. Escala para milhares de clientes pequenos
  sem multiplicar conexões/migrations. Isolamento em três camadas:
  1. O tenant vem **sempre** do claim `tid` do JWT (`CurrentUser.requireTenantId()`), nunca do
     corpo ou de parâmetros da requisição.
  2. Todo método de repositório de negócio recebe o `tenantId` explicitamente
     (`findByIdAndTenantId`, `findAllByTenantId…`); ID de outro tenant → 404, sem revelar
     existência. *(Revisado na Etapa 2: `@TenantId` do Hibernate foi descartado — exige resolver
     preso à thread e complica webhooks, jobs do worker e o SUPER_ADMIN, que não têm tenant.)*
  3. Testes de integração dedicados que provam que o tenant A não lê/edita/apaga dados do B.
  4. *(Etapa 7, opcional)* Row-Level Security no PostgreSQL como defesa em profundidade.

### D2. Filas e processamento — PostgreSQL como verdade + Redis Streams  ✅ implementado (Etapa 5)
- *Alternativas:* só `@Scheduled` + polling no banco; Redis ZSET como fila de atraso; RabbitMQ.
- *Escolha:* cada `Publication` é um registro no PostgreSQL (status, `scheduled_at`, tentativas).
  Um **agendador** move publicações vencidas para um **Redis Stream** (consumer group); o
  **worker** consome, envia via Evolution e confirma (`XACK`). Mensagens não confirmadas são
  re-reivindicadas (`XAUTOCLAIM`). Isso dá retentativas, backoff e tolerância a falhas sem
  adicionar outro broker.
- *Anti-duplicidade:* restrição única `(campaign_id, offer_id, group_id, slot)` no banco +
  chave de idempotência `SET NX` no Redis antes do envio + transição de status
  `PENDING→PROCESSING` com `UPDATE ... WHERE status='PENDING'` (compare-and-set).
- *Antispam:* token bucket no Redis por número e por grupo, com limites vindos do plano e de
  configuração global; intervalo mínimo entre mensagens; janela de horário permitido.
- *Como ficou na Etapa 5:* a fila carrega só o id; a garantia contra duplicidade é o
  compare-and-set no banco (a restrição única é `(campaign_id, run_number, offer_id, group_id)`).
  Em vez de `XAUTOCLAIM`, mensagens de consumidores parados há mais de 5 min são descartadas da
  fila e a publicação (ainda PENDING) volta pelo enfileirador — mais simples e equivalente, já que
  o banco é a verdade. Publicação presa em PROCESSING vira FAILED (sem reenvio). Limites no Redis:
  `pub:next:{número}` (próximo envio permitido), `pub:h:*`/`pub:d:*` (contadores por hora/dia) e
  `pub:lock:{número}` (um envio por vez).

### D3. Worker — mesmo artefato, container separado  ✅ implementado (Etapa 5)
- *Escolha:* o worker é o mesmo JAR com `GRUPIX_ROLE=worker` (sem endpoints públicos). Evita
  duplicar entidades/repos e permite escalar envios separadamente da API. Componentes do worker
  usam `@WorkerRole` (ativos em `worker` e `all`; desligados em `api`). O worker não publica porta.

### D4. Autenticação — JWT curto + refresh token rotativo em cookie HttpOnly  ✅ implementado
- *Access token:* JWT HS256 (segredo ≥ 256 bits em `JWT_SECRET`), claims `sub`, `tid`, `role`, validade de 15 min,
  mantido **apenas em memória** no frontend (não em localStorage → mitiga XSS).
- *Refresh token:* opaco, aleatório, armazenado **com hash** no banco, enviado em cookie
  `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`, rotacionado a cada uso com detecção de
  reuso (reuso após 30 s de tolerância revoga a família inteira; a tolerância cobre várias abas
  renovando ao mesmo tempo).
- Senhas com BCrypt (custo 12). Rate limit (janela fixa no Redis) em cadastro, login e
  recuperação de senha.

### D5. Evolution API — camada anticorrupção  ✅ decidido
- `EvolutionApiClient` é o único ponto HTTP com a Evolution. Serviços de domínio usam
  interfaces próprias (`WhatsAppGateway`), não DTOs da Evolution.
- Webhooks: configurados **por instância** pelo backend, apontando para
  `http://backend:8080/webhooks/evolution/{instanceId}` com um **segredo aleatório por instância**
  (a Evolution v2 não assina payloads com HMAC). Validação: segredo + rede interna + instância
  existente. O segredo vai no header `X-Grupix-Webhook-Secret` (só o SHA-256 é guardado;
  comparação em tempo constante) e o campo `instance` do evento precisa bater com o número.
  Idempotência por hash do corpo no Redis (`SET NX`, 24 h). Atualizações de status usam
  bloqueio da linha para não competir com ações do usuário (ex.: exclusão).
- O backend usa apenas a API key global (variável de ambiente); tokens por instância da
  Evolution não são usados nem armazenados.
- QR Code: buscado sob demanda pelo backend e repassado ao frontend autenticado com
  `Cache-Control: no-store`; nunca persistido; o painel renova a cada ~40 s.
- Nome técnico na Evolution: `gx-<uuid>` — o nome que o cliente vê fica só no Grupromo.

### D6. Pagamentos — porta `PaymentGateway`  ⏳ decisão pendente (Etapa 6)
- Regras de assinatura dependem só da interface; o provedor é um adaptador.
- *Candidatos (Brasil, PIX + boleto + cartão recorrente):* **Asaas** (recomendado: API simples,
  sandbox gratuito, assinaturas nativas), Mercado Pago, Stripe (PIX limitado), Pagar.me.

### D7. Armazenamento de imagens  ✅ decidido (2026-12-17): disco do servidor
- Interface `MediaStorage`; implementação `LocalDiskMediaStorage` no volume `grupix-uploads`
  (`/data/uploads/<tenantId>/<uuid>.<ext>`). Chaves geradas pelo sistema; o caminho é conferido
  para nunca sair da pasta raiz.
- *Por quê:* funciona sem conta nem credenciais externas e atende um único servidor.
  *Custo:* o backup do volume é responsabilidade da operação, e com mais de um servidor será
  preciso migrar para S3/R2 (basta outra implementação da interface; as telas não mudam).
- Upload: tipo identificado pelo conteúdo (JPEG/PNG), dimensões checadas antes de decodificar
  (≤ 4096 px, ≤ 16 MP), imagem recodificada (remove EXIF/GPS e dados anexados), 5 MB. O
  navegador converte WEBP/AVIF/GIF e imagens grandes para JPG antes de enviar.
- Leitura só autenticada e da própria empresa (`GET /api/v1/media/{id}`, cache privado). O
  envio ao WhatsApp (Etapa 5) usará o conteúdo em base64, sem URL pública.
- Imagens que nenhuma oferta usa há mais de 24 h são apagadas de hora em hora.

### D8. Envio de e-mail (recuperação de senha)  ✅ implementado (provedor de produção pendente)
- SMTP genérico via Spring Mail (funciona com Amazon SES, Resend, Brevo, Mailgun).
  Em dev, Mailpit no Compose para capturar e-mails sem enviar.

## 5. Modelo de dados (planejado)

As tabelas são criadas incrementalmente por migrations Flyway em cada etapa.

```mermaid
erDiagram
    PLAN ||--o{ SUBSCRIPTION : "define limites"
    TENANT ||--o{ SUBSCRIPTION : possui
    SUBSCRIPTION ||--o{ PAYMENT : gera
    TENANT ||--o{ USER : possui
    ROLE ||--o{ USER : "atribuído a"
    TENANT ||--o{ WHATSAPP_INSTANCE : conecta
    TENANT ||--o{ WHATSAPP_GROUP : sincroniza
    WHATSAPP_GROUP ||--o{ GROUP_SENDER : "autoriza"
    WHATSAPP_INSTANCE ||--o{ GROUP_SENDER : "publica em"
    TENANT ||--o{ OFFER : cadastra
    TENANT ||--o{ MESSAGE_TEMPLATE : cria
    TENANT ||--o{ CAMPAIGN : cria
    CAMPAIGN }o--o{ OFFER : inclui
    CAMPAIGN }o--o{ WHATSAPP_GROUP : "publica em"
    CAMPAIGN ||--o{ SCHEDULE : agenda
    CAMPAIGN ||--o{ PUBLICATION : gera
    PUBLICATION ||--o{ PUBLICATION_ATTEMPT : registra
    TENANT ||--o{ AUDIT_LOG : registra

    TENANT { uuid id PK; string name; string status; timestamptz created_at }
    USER { uuid id PK; uuid tenant_id FK; citext email; string password_hash; string role }
    PLAN { uuid id PK; string code; numeric price; int max_instances; int max_groups; jsonb features }
    SUBSCRIPTION { uuid id PK; uuid tenant_id FK; uuid plan_id FK; string status; date current_period_end }
    WHATSAPP_INSTANCE { uuid id PK; uuid tenant_id FK; string display_name; string evolution_name; string status; bytea token_enc }
    WHATSAPP_GROUP { uuid id PK; uuid tenant_id FK; string remote_jid; string name; int participants; bool enabled; bool favorite }
    GROUP_SENDER { uuid id PK; uuid group_id FK; uuid instance_id FK; int priority; string authorization_status }
    OFFER { uuid id PK; uuid tenant_id FK; string title; numeric original_price; numeric promo_price; string url; string marketplace; string status }
    CAMPAIGN { uuid id PK; uuid tenant_id FK; string name; string status; uuid template_id FK }
    PUBLICATION { uuid id PK; uuid tenant_id FK; uuid campaign_id FK; uuid offer_id FK; uuid group_id FK; uuid instance_id FK; timestamptz scheduled_at; string status }
    PUBLICATION_ATTEMPT { uuid id PK; uuid publication_id FK; uuid instance_id FK; string outcome; string error_code; timestamptz at }
```

Convenções: PK `uuid` (`gen_random_uuid()`), `created_at`/`updated_at` `timestamptz` em UTC,
`tenant_id NOT NULL` + índice em toda tabela de negócio, valores monetários `numeric(12,2)`,
limites de plano em colunas/JSONB (novos planos sem alterar código).

## 6. Riscos técnicos

| Risco | Impacto | Mitigação |
|---|---|---|
| **A Evolution API usa uma conexão não oficial do WhatsApp (Baileys/WhatsApp Web).** Os Termos do WhatsApp restringem automação; números podem ser banidos. | Alto — perda de números do cliente | Limites conservadores e configuráveis, intervalos aleatórios, apenas grupos autorizados, pausa automática em sinais de restrição **sem** trocar de número para contornar; comunicar o risco nos termos de uso do Grupromo. Avaliar a API oficial (WhatsApp Cloud API) no futuro — ela **não** suporta envio a grupos hoje. |
| Mudanças incompatíveis entre versões da Evolution API | Médio | Imagem com tag fixa (`EVOLUTION_IMAGE_TAG`), camada anticorrupção, testes de contrato do client. |
| Vazamento de dados entre tenants | Crítico | D1 + testes obrigatórios de isolamento em cada módulo. |
| Publicações duplicadas ou perdidas em falhas | Alto | D2: estado no banco, CAS de status, idempotência, re-claim de pendentes. |
| Consumo de memória da Evolution com muitas instâncias | Médio | Monitorar por instância; escalar horizontalmente com múltiplas Evolution (roteamento por instância) quando necessário. |
| LGPD (dados de contatos/participantes) | Médio | Não persistir mensagens nem contatos além do necessário (`DATABASE_SAVE_DATA_*=false`), política de retenção, auditoria. |
| Inadimplência e bloqueio de recursos | Médio | Máquina de estados da assinatura com período de carência; bloqueio de envio, não de acesso aos dados. |
