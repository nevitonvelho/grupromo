# Grupromo

Plataforma SaaS para gerenciamento e automação de publicações de ofertas em grupos do WhatsApp.
Cada cliente conecta seus próprios números, organiza grupos, cadastra ofertas e agenda campanhas
pelo painel web.

> **Status:** Etapas 1–3 concluídas (fundação, contas e usuários, conexão do WhatsApp). Veja o progresso em [DEVELOPMENT.md](DEVELOPMENT.md).

## Início rápido

Pré-requisitos: Docker 24+ com Docker Compose v2.

```bash
cp .env.example .env
# Substitua todos os CHANGE_ME por segredos fortes:
#   openssl rand -hex 32
docker compose up -d --build
```

Acesse <http://localhost:8080>, clique em **Criar conta** e depois em **WhatsApp → Adicionar
número** para conectar seu WhatsApp pelo QR Code. E-mails de recuperação de senha chegam na
caixa de entrada de desenvolvimento em <http://localhost:8025>.

## Documentação

| Documento | Conteúdo |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Arquitetura, estrutura de pastas, decisões técnicas, modelo de dados, riscos |
| [docs/DOCKER.md](docs/DOCKER.md) | Serviços, volumes, desenvolvimento local, produção |
| [docs/API.md](docs/API.md) | Convenções da API, erros, Swagger |
| [docs/EVOLUTION.md](docs/EVOLUTION.md) | Integração com a Evolution API |
| [DEVELOPMENT.md](DEVELOPMENT.md) | Progresso, decisões e próximas tarefas |

## Testes

```bash
cd backend  && mvn verify          # unitários + integração (Testcontainers: requer Docker)
cd frontend && npm test            # Vitest
cd frontend && npm run lint && npm run typecheck
```

## Stack

React + Vite + TypeScript + Ant Design · Java 21 + Spring Boot 3.5 · PostgreSQL 17 · Redis 7 ·
Evolution API v2 · Docker Compose.
