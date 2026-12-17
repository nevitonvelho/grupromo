# Docker e ambiente

## Serviços

| Serviço | Imagem | Porta no host | Volume | Health check |
|---|---|---|---|---|
| `frontend` | build local (nginx-unprivileged) | `${FRONTEND_BIND}:${FRONTEND_PORT}` → 8080 | — | `GET /healthz` |
| `backend` | build local (Temurin 21 JRE, usuário não-root) | nenhuma | `grupix-uploads` (imagens das ofertas) | `GET /actuator/health/liveness` |
| `postgres` | `postgres:17-alpine` | nenhuma | `postgres-data` | `pg_isready` |
| `redis` | `redis:7.4-alpine` (senha, AOF) | nenhuma | `redis-data` | `redis-cli ping` |
| `evolution-api` | `evoapicloud/evolution-api:${EVOLUTION_IMAGE_TAG}` | nenhuma | `evolution-instances` | `GET /` |
| `mailpit` | `axllent/mailpit:v1.34` (SMTP de desenvolvimento) | `127.0.0.1:${MAILPIT_UI_PORT:-8025}` (caixa de entrada) | — | imagem (embutido) |

Todos os serviços estão na rede `grupix-internal`. Somente o frontend (e a caixa de entrada do
Mailpit, em dev) publicam porta, por padrão apenas em `127.0.0.1`. Em produção, remova o
`mailpit` e aponte `SMTP_*` para o provedor real.

Variáveis adicionadas nas Etapas 2–3: `JWT_SECRET` (obrigatória, ≥ 32 bytes), `COOKIE_SECURE`
(`true` com HTTPS), `APP_PUBLIC_URL` (base dos links de e-mail), `SMTP_HOST/PORT/USERNAME/PASSWORD`,
`MAIL_FROM`, `GRUPIX_ADMIN_EMAIL/PASSWORD` (SUPER_ADMIN inicial, opcional),
`EVOLUTION_WEBHOOK_BASE_URL`, `WHATSAPP_MAX_INSTANCES_PER_TENANT`.

O PostgreSQL hospeda dois bancos: `grupix` (aplicação) e `evolution` (Evolution API), com usuários
distintos. O banco da Evolution é criado por `infrastructure/postgres/init/01-create-evolution-db.sh`
**somente na primeira inicialização do volume**. Se você alterar `EVOLUTION_DB_*` depois disso,
recrie o volume (`docker compose down -v` — apaga os dados) ou crie o banco manualmente.

## Comandos

```bash
cp .env.example .env            # preencha os segredos (openssl rand -hex 32)
docker compose up -d --build    # sobe tudo
docker compose ps               # estado e health checks
docker compose logs -f backend  # logs (JSON/ECS no perfil prod)
docker compose down             # para (mantém volumes)
docker compose down -v          # para e APAGA os dados
```

Painel: <http://localhost:8080>. Status público: <http://localhost:8080/api/v1/system/status>.

## Desenvolvimento local (hot reload)

O overlay `docker-compose.dev.yml` expõe a infraestrutura somente em `127.0.0.1`:

| Serviço | Porta local | Variável |
|---|---|---|
| PostgreSQL | 5433 | `DEV_POSTGRES_PORT` |
| Redis | 6380 | `DEV_REDIS_PORT` |
| Evolution API | 8085 | — |

```bash
# 1. infraestrutura
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d postgres redis evolution-api

# 2. backend (porta 8081, perfil dev, Swagger em /swagger-ui.html)
cd backend
set -a; source ../.env; set +a
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run

# 3. frontend (porta 5173, proxy /api → 127.0.0.1:8081)
cd frontend
npm install
npm run dev
```

As portas 5433/6380 evitam conflito com PostgreSQL/Redis já instalados na máquina.

## Produção

- Coloque um proxy reverso com HTTPS (Caddy, Traefik ou Nginx + Let's Encrypt) na frente do
  `frontend` e mantenha `FRONTEND_BIND=127.0.0.1` se o proxy estiver no mesmo host.
- `CORS_ALLOWED_ORIGINS` deve conter apenas o domínio HTTPS do painel.
- `SWAGGER_ENABLED=false`.
- Faça backup do volume `postgres-data` (ex.: `pg_dump` agendado), de `evolution-instances` e de
  `grupix-uploads` (imagens das ofertas).
- Os logs do backend são JSON (formato ECS) com `requestId` — prontos para Loki/ELK.
