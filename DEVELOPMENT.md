# DEVELOPMENT — progresso do GRUPIX

## Roadmap

| Etapa | Escopo | Situação |
|---|---|---|
| 1 | Fundação: estrutura, Docker Compose, PostgreSQL, Redis, Evolution, Spring Boot, Vite + React + AntD | ✅ Concluída (2026-12-17) |
| 2 | Autenticação: cadastro, login, JWT + refresh, tenants, usuários, papéis, recuperação de senha | ✅ Concluída (2026-12-17) |
| 3 | WhatsApp: instâncias, QR Code, webhooks, status | ✅ Concluída (2026-12-17) |
| 4 | Grupos, ofertas, upload de imagens, modelos de mensagem | ✅ Concluída (2026-12-17) |
| 5 | Campanhas, agendamentos, filas, worker, retentativas, histórico | ⏭️ Próxima |
| 6 | Dashboard, relatórios, planos, assinaturas, pagamentos | — |
| 7 | Painel administrativo, monitoramento, hardening, deploy | — |

## Etapa 1 — Fundação ✅

### Entregue
- **Infra:** `docker-compose.yml` com frontend, backend, PostgreSQL 17, Redis 7.4 e Evolution API
  v2.3.7; health checks em todos os serviços; rede interna; volumes persistentes; apenas o
  frontend publica porta (em `127.0.0.1` por padrão). Banco e usuário dedicados para a Evolution.
  Overlay `docker-compose.dev.yml` para desenvolvimento com hot reload.
- **Backend:** Spring Boot 3.5 / Java 21 com virtual threads; Flyway (`V1__baseline`: pgcrypto,
  citext, função `set_updated_at`); Security stateless com *deny by default*; CORS restritivo
  por lista explícita (rejeita `*`); headers de segurança; erros RFC 9457 (sem stack traces);
  `X-Request-Id` com proteção contra log injection; logs estruturados ECS em produção;
  Actuator expondo apenas `health`/`info` sem detalhes; OpenAPI (Swagger apenas em dev);
  `EvolutionApiClient` isolado + health indicator; endpoint público `/api/v1/system/status`
  com cache de 10 s.
- **Frontend:** Vite + React 19 + TS estrito + Ant Design 6 com o tema da marca; layout com
  sidebar (recolhível; drawer no mobile) e topo; TanStack Query, Zustand, Axios centralizado com
  tratamento de Problem Details; Visão geral com a situação real da plataforma; módulos de etapas
  futuras exibem estado explícito "ainda não disponível — Etapa N" (sem botões falsos ou dados
  fictícios). nginx não-root com CSP e headers de segurança, cache imutável de assets.

### Validação executada
- `mvn verify`: **10 testes OK** — integração com PostgreSQL e Redis reais (Testcontainers):
  migration aplicada, status público, liveness sem detalhes, 401 em Problem Details, actuator
  sensível não exposto, CORS permitindo só origens configuradas; unitários de CORS e RequestId.
- Frontend: `tsc -b` ✔, `eslint` ✔, **4 testes Vitest OK**, `vite build` ✔.
- `docker compose up -d --build`: 5 serviços *healthy*; `/api/v1/system/status` → todos `UP`;
  SPA servindo rotas profundas; rota protegida → 401; somente a porta do frontend no host;
  Evolution aceita a API key correta e rejeita a incorreta (401).
- Fluxo dev: overlay + `mvn spring-boot:run` (perfil dev) → status `UP`, Swagger 200.

### Decisões registradas
Ver [docs/ARCHITECTURE.md §4](docs/ARCHITECTURE.md#4-decisões-técnicas): D1 multi-tenancy por
coluna `tenant_id` (filtro explícito nos repositórios — ver Etapa 2); D2 PostgreSQL como verdade + Redis Streams; D3 worker como
mesmo JAR em container separado; D4 JWT 15 min em memória + refresh rotativo em cookie HttpOnly;
D5 camada anticorrupção para a Evolution com webhook por instância e segredo próprio.

Escolhas de versão: dependências do frontend instaladas com `npm --before` (somente versões
publicadas há ≥ 2 semanas); TypeScript 5.9 (a 7.x nativa ainda é nova para o ecossistema de lint).

## Etapas 2 e 3 — Autenticação, empresas, usuários e WhatsApp ✅

### Entregue — backend
- **Migrations:** `V2__auth_tenants_users` (`tenants`, `users` com e-mail `citext` único global e
  CHECK *SUPER_ADMIN ⇔ sem tenant*, `refresh_tokens`, `password_reset_tokens`, `audit_logs`) e
  `V3__whatsapp_instances`.
- **Autenticação:** cadastro cria empresa + TENANT_ADMIN; login com tempo constante (hash fictício
  para e-mail inexistente); access token JWT HS256 de 15 min (claims `sub`, `tid`, `role`);
  refresh token opaco (só o SHA-256 vai ao banco) em cookie `grupix_rt` HttpOnly/SameSite=Strict/
  `Path=/api/v1/auth`, rotacionado a cada uso; reuso fora da janela de 30 s revoga a família.
  Recuperação de senha por e-mail (token de 1 h, uso único, resposta sempre 202 — não revela se o
  e-mail existe); redefinir/alterar senha encerra as outras sessões. BCrypt custo 12.
- **Rate limit (Redis):** cadastro 5/h por IP; login 20/5 min por IP e 8/15 min por e-mail;
  recuperação de senha limitada por IP e e-mail. Chaves com hash (sem e-mail em claro no Redis).
- **Papéis:** SUPER_ADMIN (sem empresa; criado no boot via `GRUPIX_ADMIN_EMAIL/PASSWORD`),
  TENANT_ADMIN e TENANT_USER com `@PreAuthorize`. Proteções: não rebaixar/excluir a si mesmo,
  manter ao menos um administrador ativo, desativar usuário encerra as sessões dele.
- **WhatsApp:** CRUD de números (`/api/v1/whatsapp/instances`), limite por empresa
  (`WHATSAPP_MAX_INSTANCES_PER_TENANT`), QR Code sob demanda (nunca persistido, `no-store`),
  sincronização de status, desconectar, excluir (remove também na Evolution). Webhook por número
  com segredo próprio em header, validação em tempo constante, idempotência por hash no Redis
  (24 h) e bloqueio da linha (`SELECT … FOR UPDATE`) para serializar webhooks e ações do usuário.
  Código 403 do WhatsApp → status **RESTRICTED**, auditado; publicações pausadas, sem troca
  automática de número.
- **Auditoria** de cadastro, login, mudanças de senha, usuários e números.

### Entregue — frontend
- Telas de entrar, criar conta, esqueci a senha e redefinir senha (React Hook Form + Zod);
  sessão restaurada pelo cookie ao abrir o app; access token só em memória; renovação
  transparente no Axios (uma única renovação simultânea; repete a requisição uma vez).
- Topo com menu do usuário (perfil, sair). **Configurações:** Perfil, Segurança (trocar senha) e
  Usuários (somente administradores: criar, editar perfil/situação, excluir).
- **WhatsApp:** lista de números com status, adicionar → QR Code na hora com contagem regressiva,
  renovação automática do QR (até 5×), detecção automática da leitura e código de pareamento;
  renomear, reconectar, desconectar, excluir. Visão geral mostra números conectados.

### Validação executada
- `mvn verify`: **42 testes OK** — autenticação (11), gestão de usuários (3), **isolamento entre
  empresas** (3: listar, ler, alterar e excluir números/usuários de outra empresa → 404), WhatsApp
  (7, incluindo regressão da corrida webhook × exclusão), cliente Evolution com servidor simulado
  (7), rate limit, fundação.
- Frontend: `tsc -b` ✔, `eslint` ✔, **9 testes Vitest OK** (renovação de sessão, fluxo do QR Code,
  validação do login), `vite build` ✔.
- Ponta a ponta na stack Docker contra a Evolution real, pelo nginx: cadastro → cookie HttpOnly →
  refresh 200 → criar número (instância e webhook com header secreto criados na Evolution) →
  QR Code real (`no-store`) → webhooks recebidos → e-mail de recuperação entregue no Mailpit →
  exclusão remove a instância na Evolution; `/webhooks` não é acessível pelo nginx.
- **Bug encontrado no teste ponta a ponta e corrigido:** a Evolution envia eventos de desconexão
  durante a exclusão; o webhook atualizava uma linha já removida (500). Corrigido com bloqueio
  pessimista da linha; teste de regressão falha sem a correção e passa com ela.

### Decisões registradas nestas etapas
- **D1 revisada:** em vez de `@TenantId` do Hibernate, todo método de repositório de negócio recebe
  o `tenantId` explicitamente (`findByIdAndTenantId`). Motivo: `@TenantId` exige um resolver
  ligado à thread, complica webhooks/jobs (sem usuário) e o SUPER_ADMIN; o filtro explícito é
  verificável na revisão de código e coberto pelos testes de isolamento.
- O tenant vem **sempre** do claim `tid` do JWT (`CurrentUser.requireTenantId()`), nunca do corpo.
- E-mail via SMTP genérico (Spring Mail); Mailpit no Compose para desenvolvimento.

## Pendências que dependem do responsável pelo produto
1. **E-mail transacional em produção:** provedor SMTP (SES, Resend, Brevo…) — basta preencher
   `SMTP_*` e `MAIL_FROM`. Em desenvolvimento, Mailpit (<http://localhost:8025>).
2. **Gateway de pagamento** (Etapa 6): recomendação Asaas; alternativas Mercado Pago, Pagar.me, Stripe.
3. ~~Armazenamento de imagens~~ — decidido: disco do servidor (D7). Incluir `grupix-uploads` no backup.
4. **Domínio e HTTPS** para produção (então `COOKIE_SECURE=true`, já o padrão).

## Etapa 4 — Grupos ✅

### Entregue
- **Migration `V4__whatsapp_groups`:** `whatsapp_groups` (único por empresa + JID; `active` é opt-in,
  começa desligado), `group_senders` (GroupSender: número ↔ grupo, papel, `ACTIVE`/`REMOVED`,
  prioridade 1 = principal) e o estado da busca de grupos em `whatsapp_instances`.
- **Sincronização:** automática quando o número conecta, ao abrir a tela pela primeira vez e pelo
  botão "Atualizar grupos". Roda em segundo plano (thread virtual), uma por número por vez, e
  grava tudo em uma transação com a linha do número bloqueada (não compete com exclusão/webhooks).
  Webhooks `groups.upsert`/`group.update` mantêm nome e "só admins" atualizados.
- **Disponibilidade de cada grupo:** *Pode publicar* (algum número participa e pode enviar),
  *Só administradores* (grupo fechado a admins e nenhum número é admin) e *Sem número*. Ativar
  para publicações só é permitido em grupos "Pode publicar" (individual → 409; em lote → `skipped`).
- **Tela Grupos:** busca (nome ou identificador), filtro por número, abas Todos/Ativos/Favoritos,
  favoritar, ativar/desativar, seleção com ações em lote, paginação no servidor, situação da
  busca por número com atualização automática enquanto roda.

### Validação executada
- `mvn verify`: **49 testes OK** (+7): contrato `fetchAllGroups` com o formato real da 2.3.7;
  sincronização, disponibilidade, ativação recusada, busca com curinga escapado, nova
  sincronização preservando preferências e marcando saídas, segundo número como alternativo
  (prioridade 2), **isolamento entre empresas** (listar, filtrar por número alheio, alterar,
  alterar em lote e sincronizar número alheio), falha da Evolution, webhooks de grupos e busca
  automática ao conectar.
- Frontend: `tsc -b` ✔, `eslint` ✔, **11 testes Vitest OK** (+2: tabela e bloqueio de ativação;
  busca automática de número nunca sincronizado), `vite build` ✔.
- Contra a Evolution real, com um número de verdade: 86 grupos retornados → 84 gravados (2
  comunidades ignoradas); 57 "Pode publicar", 27 "Só administradores"; ≈30 s. Segunda
  sincronização: 0 novos, 0 duplicados; segundo pedido durante a busca não inicia outra.

### Fora do escopo por enquanto
- Escolher o número principal/secundário pela tela (a prioridade já é gravada; a escolha entra com as
  campanhas na Etapa 5, onde é usada).
- Categorias/etiquetas de grupos.
- Ressincronização periódica automática (hoje: ao conectar, manual e por webhook).

## Etapa 4 — Ofertas, imagens e modelos de mensagem ✅

### Entregue
- **Migration `V5__offers_media_templates`:** `media_files`, `offers` (preço promocional < original
  garantido também no banco) e `message_templates` (um padrão por empresa, índice parcial único).
- **Imagens (D7 — disco do servidor):** ver [ARCHITECTURE.md §D7](docs/ARCHITECTURE.md). Volume
  `grupix-uploads`; limpeza de imagens sem uso a cada hora (`@Scheduled`, desligado nos testes).
- **Ofertas:** preço obrigatório (o que o cliente paga) e "preço antes do desconto" opcional, exibido riscado só em promoções; cadastrar, editar, excluir, duplicar, pesquisar (título, cupom, categoria), filtrar por
  loja e situação; desconto calculado; loja detectada pelo domínio do link (editável); o link
  é só validado (http/https com domínio), o GRUPIX nunca o acessa.
- **Modelos de mensagem:** variáveis `{titulo} {descricao} {preco_original} {preco_promocional}
  {desconto} {cupom} {link} {marketplace} {categoria}`; linha com variável sem valor é omitida
  (oferta sem cupom não publica "Cupom: "); variável desconhecida é recusada ao salvar; renderização
  única no backend (`MessageRenderer`), a mesma que as campanhas vão usar.
- **Tela Ofertas:** tabela com miniatura, preço de/por e desconto, cupom copiável; formulário em
  painel lateral com prévia ao vivo no estilo WhatsApp (negrito, itálico, tachado, links) e
  escolha do modelo; aviso quando o texto passa de 1024 caracteres (limite de legenda de imagem);
  aba **Modelos de mensagem** com editor, botões de variáveis inseridas no cursor e prévia.

### Validação executada
- `mvn verify`: **60 testes OK** (+11): renderizador (formato de preço pt-BR, omissão de linhas,
  caracteres especiais), ofertas (CRUD, filtros, busca por cupom, duplicar, preço/link inválidos),
  imagens (conteúdo falso recusado, dimensão excessiva recusada, dados anexados removidos na
  recodificação, cache privado), limpeza de imagens sem uso, modelos (padrão automático, variável
  desconhecida, nome duplicado, troca de padrão) e **isolamento entre empresas** (ler, editar,
  duplicar, excluir oferta alheia, ler imagem alheia, usar imagem alheia, prévia de oferta alheia).
- Frontend: `tsc -b` ✔, `eslint` ✔, **15 testes Vitest OK** (+4: formulário com detecção de loja,
  desconto e envio; validação de preço; formatação WhatsApp sem interpretar HTML), `vite build` ✔.
- Ponta a ponta na stack Docker, pelo nginx: upload PNG 800×800 → recodificado; WEBP falso → 422;
  8 MB → 413 com mensagem em português; oferta com loja detectada (Mercado Livre) e 40% de
  desconto; prévia completa; imagem servida só com token (sem token → 401).

### Fora do escopo por enquanto
- Importar dados automaticamente a partir do link do produto (exigiria acessar sites de terceiros).
- Validade da oferta (data de expiração).

## Próximas tarefas — Etapa 5
- [ ] Campanhas: ofertas × grupos × números, modelo e texto ajustável, imediata/agendada/recorrente.
- [ ] Publicações (uma por oferta × grupo) com PENDING/PROCESSING/SENT/FAILED/CANCELLED.
- [ ] Fila no Redis + worker (D2/D3), retentativas com backoff, prevenção de duplicidade.
- [ ] Limites anti-spam configuráveis; número alternativo só em falha técnica (nunca em restrição).
- [ ] Envio pela Evolution (`sendMedia` com imagem em base64 / `sendText`); histórico.
