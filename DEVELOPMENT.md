# DEVELOPMENT — progresso do Grupromo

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
  é só validado (http/https com domínio), o Grupromo nunca o acessa.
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

## Etapa 5 — Campanhas, agendamentos, worker e histórico 🟡 (falta o 1º envio real)

### Entregue
- **Migration `V6__campaigns_publications`:** `campaigns` (+ `campaign_offers`, `campaign_groups`,
  `campaign_instances`), `publications` (uma por oferta × grupo × execução, com nomes copiados
  para o histórico sobreviver a exclusões; único por campanha+execução+oferta+grupo) e
  `publication_attempts` (cada tentativa, com o número usado).
- **Campanhas:** ofertas × grupos × números; modelo + texto ajustável só para a campanha;
  agendamento **agora**, **uma vez** (data/hora) ou **recorrente** (a cada 30 min a 1 semana, com
  término opcional); janela de horário (pode atravessar a meia-noite; fuso de Brasília);
  intervalo entre mensagens. Validação na criação: ofertas ativas, grupos ativos, cada grupo com
  ao menos um número escolhido apto a publicar, números não restringidos, variáveis válidas,
  texto dentro do limite do WhatsApp para cada oferta. Editar só antes da 1ª execução; pausar,
  retomar, cancelar (cancela as pendentes); cancelar uma publicação isolada.
- **Worker (D2/D3):** container `worker` (mesmo JAR, `GRUPIX_ROLE=worker`). Planejador (5 s) →
  publicações no banco; enfileirador (3 s) → Redis Stream `grupix:publications`; consumidores
  (2 threads virtuais) → reivindicação com compare-and-set no banco (PENDING→PROCESSING) →
  envio fora de transação → resultado. Execução recorrente que encontra a anterior ainda em
  andamento é pulada (não acumula); execuções perdidas com o servidor parado não são
  recuperadas em sequência.
- **Anti-spam (decidido com o cliente):** por número, intervalo mínimo de 45 s + até 50%
  aleatório, 30/hora, 200/dia (Redis, valem para vários workers); mesma oferta no mesmo grupo
  não repete em 12 h; um envio por vez por número. Configurável em `grupix.publishing.*`.
- **Falhas:** erro técnico (5xx, sem resposta, 404/408/429/401) → nova tentativa em 1, 4, 16 min,
  preferindo outro número apto do grupo; recusa (outros 4xx) → falha imediata; 4 tentativas no
  máximo. **Número restringido → campanha pausada** com motivo visível e auditoria, sem trocar de
  número; retomar é recusado enquanto a restrição continuar. Envio interrompido (worker caiu
  durante o envio) → falha com orientação para conferir no grupo; **nunca reenviamos** (o
  WhatsApp pode já ter recebido).
- **Telas:** **Campanhas** (lista, filtros, assistente em 6 passos com prévia por oferta,
  estimativa de duração e avisos de limites; detalhe com números e publicações), **Agendamentos**
  (próximas execuções), **Histórico** (filtros por situação, campanha, número e período).

### Validação executada
- `mvn verify`: **70 testes OK** (+10): ponta a ponta com o worker passo a passo (texto
  renderizado, espaçamento entre mensagens, conclusão da campanha, bloqueio de repetição em
  12 h), validações (grupo inativo, grupo sem número apto, variável desconhecida, intervalo,
  data no passado, recorrência < 30 min, oferta inativa, outra empresa), agendamento/edição/
  pausa/retomada/cancelamento, nova tentativa com número alternativo, recusa 4xx, número
  restringido pausa a campanha, envio interrompido, caminho real do agendador e fila Redis;
  janela de horário e recorrência (unitários).
- Frontend: `tsc -b` ✔, `eslint` ✔, **18 testes Vitest OK** (+2: assistente completo com grupo
  bloqueado quando o número não pode publicar; estimativa), `vite build` ✔.
- Stack Docker: `worker` saudável, consumidores ativos, V6 aplicada. Na subida, a stack revelou
  dois defeitos que os testes não pegavam (transação do agendador e criação concorrente do
  consumer group) — corrigidos e cobertos por teste.

### Pendente para fechar a etapa
- [x] Primeiro envio real ao grupo de teste "Teste Grupix🚀" (feito pelo cliente: imagem + legenda OK).

### 5.1 — Links de grupos com rotação (pedido do cliente) 🟡 (falta teste real)
- **Migration `V7__group_links`:** `group_links`; `whatsapp_groups` ganha `link_id`, `link_seq`,
  `link_state` (PREPARED/CURRENT/FULL) e `invite_code`; `campaign_links`.
- **Link público** `GET /g/{slug}` (sem login, sem cache) → 302 para `https://chat.whatsapp.com/{código}`
  do grupo atual; conta acessos; link pausado/inexistente → página "grupo indisponível" (404).
- **Rotação (decidido com o cliente: criar antes, trocar no limite):** padrão limite 1000, cria o
  próximo em 950, troca em 990 (configurável; máx. 1024). Worker confere cada link a cada 30 s
  (`findGroupInfos`). Nome: "Nome #02", "#03"…; o número da sequência só avança quando o grupo é
  criado. Grupos novos: descrição, "só admins enviam", foto, ativos para publicação.
- **Participante obrigatório:** o WhatsApp não cria grupo só com o criador; entram os outros
  números conectados da empresa (viram admins e números alternativos) e/ou telefones extras.
- **Primeiro grupo:** novo "Nome #01" ou um grupo existente em que o número é administrador.
- **Campanhas (decidido: automático):** podem escolher links; cada execução publica em todos os
  grupos da sequência que já receberam pessoas (o preparado, vazio, fica de fora).
- Tela **Links de grupos** (menu): cartões com link copiável, ocupação do grupo atual, acessos,
  erros e grupos da sequência; formulário de criação/edição.
- **Ajustes pedidos pelo cliente (V8, V9):** participantes iniciais escolhidos um a um (nenhum
  número entra sozinho) e opção de virar administrador (desligada por padrão); posição do número
  no nome ("Nome #10" ou "#10 Nome") e número inicial da sequência (vale até o 1º grupo ser criado).
- **Aplicar alterações aos grupos existentes (V12, pedido do cliente):** ao editar o link, nome e
  numeração, descrição, foto e "só administradores" podem ser aplicados a toda a sequência; o worker
  (`GroupSettingsApplier`) altera um grupo por link a cada 5 s, com até 5 tentativas. A Evolution não
  permite apagar descrição ou foto, só trocar.
- **Só administradores editam os dados (V13):** permissão separada de "só admins enviam"; ligada por padrão.
- Testes: 74 backend, 23 frontend.

### 5.2 — Extensão do Chrome (pedido do cliente) 🟡 (falta teste nas lojas reais)
- **Pasta `extension/`** (Manifest V3, sem build): painel lateral que lê o produto aberto na Amazon,
  Mercado Livre ou Shopee (título, preço, preço "de", imagem), cria a oferta e pode incluí-la numa
  campanha. Instalação e uso em `extension/README.md`.
- **Login (decidido com o cliente: e-mail e senha):** `POST /api/v1/extension/login` usa a mesma
  checagem do painel (rate limit, auditoria `EXTENSION_LOGIN`) e devolve um token opaco `gpxe_…`
  (hash em `extension_sessions`, V10; 30 dias deslizantes; máx. 5 por usuário). A extensão troca esse
  token por access tokens de 15 min com `scp=extension`. Esses tokens só passam nas rotas de
  `ExtensionScope`: ofertas, imagens, listar campanhas e incluir oferta. Não mexe no cookie do painel.
  Senha trocada, redefinida ou usuário desativado desconecta as extensões.
- **Incluir oferta em campanha em andamento (decidido: vale a partir da próxima execução):**
  `POST /api/v1/campaigns/{id}/offers`. Só campanhas ativas ou pausadas com próxima execução e até 20
  ofertas; o resumo ganhou `acceptsOffers`. Incluir de novo não duplica.
- **Afiliado (decidido: automático + colar):** Amazon com a tag do associado; Shopee com o ID de
  afiliado (link longo `an_redir`); Mercado Livre pela barra de afiliados do anúncio (código
  adaptado do ComparaCel); sempre dá para colar.
- **Imagem:** baixada pela extensão (CDNs das lojas), convertida para JPEG (máx. 1600 px) e enviada
  por `POST /api/v1/media`; o servidor continua sem acessar URLs externas.
- **CORS:** `CORS_EXTENSION_ORIGINS` (padrão `chrome-extension://*`; em produção, fixar o ID).
- Painel: **Configurações → Extensão do navegador** lista e desconecta navegadores.
- Testes: 78 backend, 25 frontend, 12 da extensão (`node --test extension/tests/*.test.mjs`).

### 5.3 — Atualização de preços (pedido do cliente) 🟡 (falta teste nas lojas reais)
- **V11:** a oferta guarda o produto de origem (`source_key`, por exemplo `AMAZON:B0…`,
  `MERCADO_LIVRE:MLB…`, `SHOPEE:loja:item`, e `source_url`, a página sem afiliado, validada por
  domínio) e `price_checked_at`. O servidor só guarda a página, nunca a acessa.
- **API:** `GET /offers/by-source`, `GET /offers/price-check` (ativas, ligadas, não conferidas há N h)
  e `POST /offers/{id}/price`. O preço "de" menor ou igual ao atual é descartado; `available=false`
  desativa a oferta, que só volta com `reactivate`. Auditoria `OFFER_PRICE_UPDATED` / `OFFER_UNAVAILABLE`.
- **Extensão 1.1:**
  - Ao abrir um produto que já é oferta, mostra o preço no Grupromo e na loja, com **Atualizar preço**
    ou **Desativar (esgotada)**.
  - Uma oferta manual com o mesmo título pode ser ligada ao produto.
  - **Atualizar preços** (página `batch/`): abre cada produto numa aba em segundo plano, com
    intervalo, e para em captcha.
  - Conferência automática diária via `chrome.alarms`, com o Chrome aberto.
  - Só desativa quando a página mostra aviso explícito de esgotado.
- **Painel:** "Preço conferido há X" na lista de ofertas (laranja depois de 24 h). No detalhe da
  campanha, aviso de ofertas com preço desatualizado.
- Testes: 80 backend, 27 frontend, 15 da extensão.

### 5.3 — Formato das imagens (V14, pedido do cliente)
- **Configurações → Imagens** (por empresa; só o administrador altera): quadrada com fundo branco
  (padrão), quadrada cortada ou original. O WhatsApp corta no balão as imagens muito altas.
- Aplicado pelo worker na hora do envio (`ImageProcessor.format`, JPEG de até 1600 px): vale também
  para ofertas antigas, e a imagem guardada não muda. As prévias do painel mostram o formato.

### 6 (parcial) — Relatórios
- `GET /api/v1/reports/publications`, agregado no banco (`ReportService`). A data é a do envio; nas que não
  saíram, o horário previsto (`due_at`). Dias e horas em Brasília; período de até 366 dias.
- Taxa de sucesso = enviadas ÷ (enviadas + falhas); canceladas não são tentativas de envio.
- Tela carregada sob demanda (`recharts`); acima de 92 dias o gráfico agrupa por semana.

### Fora do escopo por enquanto
- Extensão: importar em lote a partir de páginas de busca; publicar na Chrome Web Store.
- Limites por plano (Etapa 6 substitui os limites globais).
- Reordenar prioridade de números por grupo pela tela (hoje: ordem de entrada no grupo).

## Marca: Grupromo (antes GRUPIX)
- Nome, logotipo e cores (azul `#2563EB` / `#1E3A8A` / `#60A5FA`) trocados em 19/12/2026; tokens em `frontend/src/app/theme.ts`.
- Identificadores internos continuam `grupix` de propósito: pacotes Java, banco, volumes, projeto do Compose, cookie
  `grupix_rt`, variáveis `GRUPIX_*`, header do webhook e fila do Redis. Renomear exige migrar dados e derruba sessões.

## Campanhas em rodadas (19/12/2026)
- Campanha recorrente = fila sem limite de ofertas. Cada rodada publica até `offersPerRun`, incluindo a cota de
  fixadas (`pinnedPerRun`, em rodízio, a cada `pinnedEveryRuns` rodadas); o resto vem da fila: primeiro
  as que nunca saíram nesta campanha, depois as publicadas há mais tempo (nunca antes do `repeat-guard`, 12 h por grupo).
- A espera (`repeatEveryMinutes`) conta do **fim** da rodada (`CampaignStateService.publicationFinished`).
- Fila em dia e sem fixadas: a rodada não acontece (nada é cancelado) e é conferida de novo após a espera.
- Fixadas ignoram as 12 h; os limites por número (intervalo, 30/h, 200/dia) valem para tudo.
- Campanhas únicas continuam publicando todas as ofertas de uma vez.
- **Sortido** (`mixOffers`, padrão ligado): `OfferMixer` afasta produtos parecidos (palavras do título, com sinônimos) das
  últimas 4 ofertas, inclusive entre rodadas, e distribui as lojas na proporção da fila. Sem aleatoriedade.
- **Ordem de envio**: em cada grupo, só a primeira publicação pendente da rodada vai para a fila; a seguinte espera ela
  terminar. `RoundSelector` escolhe a rodada e também alimenta `upcomingOfferIds` (próximos envios na tela).

## Capacidade e contingência dos números (19/12/2026)
- **Distribuição:** `PublicationProcessor` usa, entre os números da campanha conectados e autorizados no grupo, o que menos
  enviou hoje e está livre; se um atinge o limite ou cai, outro assume. Antes, só o de maior prioridade enviava.
  Número **restringido** continua pausando a campanha, sem troca automática.
- **`CapacityService`** (`GET /reports/capacity`, painel na tela WhatsApp): dia mais cheio dos últimos 7 (hoje incluso) ÷ 80%
  do limite diário = números necessários; recomendado = necessários + 1 de reserva. Só conta como apto o número
  conectado, em campanha ativa e que pode publicar em algum grupo ativo.
- Grupos "sem reserva" = só um número apto consegue publicar; "sem número" = nenhum.
- **Administrador automático (V20, pedido do cliente):** `AdminPromoter` (worker, 20 s) promove os números das campanhas
  ativas ou pausadas (não rascunhos) que são participantes comuns nos grupos delas (diretos ou de links). Quem promove é outro número conectado da
  empresa que já é admin. Tentativas em 1, 4, 16, 64 min… e depois diárias; salvar a campanha recomeça. Nas 5 primeiras, publicações
  em grupo só de admins esperam.
- **Entrada automática nos grupos (V21, pedido do cliente):** `CampaignGroupKeeper` (worker) consulta os participantes de cada
  grupo em campanha ativa ou pausada a cada 15 min (e logo após salvar a campanha), corrige papel/situação dos números da empresa
  e adiciona os da campanha que faltam, um por administrador a cada rodada. Com 403/408 (privacidade, saiu há pouco) o número
  entra pelo convite. Mesmo espaçamento de tentativas (`group_join_attempts`). Se algum participante vier só com LID, não
  adiciona nem marca saída. A etapa Números avisa quem está fora e quem precisa ser adicionado à mão.

## Visão geral (19/12/2026)
- Painel do dia: pendências (`attention.ts`), enviadas hoje, campanhas, grupos e números; gráfico de 7 dias (dos Relatórios,
  carregado sob demanda), próximos envios, últimas ofertas enviadas e uso dos números. Sem endpoint novo.
- O detalhe da situação da plataforma aparece só para usuários sem empresa; os demais veem o indicador no topo.

## Integração com Amazon e Shopee (V22, 27/12/2026, pedido do cliente)
- Cada empresa conecta a própria conta em **Configurações → Lojas** (só administradores). O pacote `store` testa as
  credenciais na loja antes de salvar; o segredo fica cifrado (AES-256-GCM, `CREDENTIALS_KEY`, preso à empresa e à loja).
- **Ofertas → Buscar nas lojas**: busca por palavras ou link e abre o formulário preenchido, com link de afiliado e foto,
  para revisão. Nada é cadastrado sem o usuário salvar.
- **Amazon:** Creators API (OAuth 2.0), que substituiu a PA-API 5; chaves antigas da PA-API não servem. A Amazon só libera
  contas com 10 vendas qualificadas em 30 dias.
- **Shopee:** Affiliate Open API do Brasil (GraphQL assinado com SHA-256). O preço é o menor entre as variações.
- As consultas usam o limite da conta de cada empresa; no painel, até 60 por minuto.
- **Conferência antes do envio (V23, pedido do cliente):** `OfferStoreChecker` consulta a API logo antes de cada publicação
  (uma consulta vale 10 min, para os vários grupos) e atualiza o preço. Produto que não existe mais ou esgotou: a oferta é
  desativada com `unavailable_reason`, a publicação é cancelada e a próxima da fila segue. Se a rodada inteira se perder
  assim, a seguinte começa na hora. Avisos em Ofertas e na Visão geral; “Conferir na loja agora” reativa se o produto voltou.
- Loja sem resposta: envia com o último preço se ele tem menos de 24 h; senão, tenta de novo mais tarde e falha com o motivo.
- **Extensão 1.4:** com a loja conectada, o link de afiliado sai pela API (conta da empresa); sem conexão ou com falha, vale
  o modo anterior (tag ou ID dos ajustes). Mercado Livre não muda.
- **Preço do Mercado Livre pelo link de afiliado (29/12/2026):** ofertas com link `meli.la` são conferidas antes do envio
  pela página pública que o cliente vê ao abrir o link (`MercadoLivreClient.findByLink`), sem login e sem conta conectada.
  Com preço no Pix, vale o de "outros meios". Anúncio pausado ou esgotado tira a oferta das campanhas; outro produto em
  destaque é recusado. Os centavos que a página omite em valores altos ficam como estavam. Uma leitura vale 1 h, até 120
  por hora por empresa. O preço pode ser maior que o visto com login (descontos da conta não aparecem).
- **Mercado Livre por sessão (V24, 29/12/2026, pedido e risco assumidos pelo cliente):** não há API de afiliados. O
  administrador envia pela extensão os cookies do próprio login, cifrados como os demais segredos, e
  `MercadoLivreClient.createLink` gera o link `meli.la` pelo mesmo pedido da barra de afiliados do site. O teste da
  conexão gera o link de uma oferta já cadastrada; a etiqueta (`partner_tag`) é lida do link `meli.la` dela. Os cookies
  só vão para esse endereço, sem seguir redirecionamentos. Se o site recusar ou pedir verificação, para com o erro: nada
  tenta contornar. A leitura de preço com a sessão foi retirada (o site pede verificação ao servidor).
- Fora do escopo por enquanto: links encurtados na busca.

## Clonagem de ofertas de grupos (V26, 29/12/2026, pedido do cliente)
- **Campanhas → Clonar grupos**: campanha do tipo `CLONE`, sem horário nem ofertas do cadastro. Acompanha grupos
  (`campaign_sources`) e publica nos grupos da empresa os produtos que aparecem neles, com o link, o texto, o preço e a
  foto da própria empresa. Texto e arte de terceiros nunca são copiados. Lojas: **Shopee** (link pela API) e **Mercado Livre** (link pela sessão).
- **Mensagens:** só os números que acompanham grupos (um por grupo) recebem `MESSAGES_UPSERT`; `CloneListeners` liga e
  desliga, trocando o segredo do webhook. `CloneIntake` descarta tudo que não vier de um grupo acompanhado e guarda
  apenas o link da loja, em `clone_links`, até a análise (no máximo 15 min). Autor e texto não são gravados nem logados.
- `CloneCollector` segue o link curto (só hosts das duas lojas, https), descobre o produto, descarta os repetidos no grupo
  (12 h), os que passam do máximo por hora e os fora do horário, e cria publicações com `product_key`, sem `offer_id`.
- **No envio** o produto é buscado de novo na loja e a foto é baixada só em memória (`CloneProducts`): nada vai para o
  cadastro nem para o disco. Parada mais de 3 h na fila, a publicação é cancelada. Limites por número, pausa por
  restrição, tentativas e histórico são os das campanhas.
- **Mercado Livre:** o link da empresa é gerado a partir da página do produto (`publications.product_url`, V27) e fica
  6 h no Redis, para um só pedido ao site servir a todos os grupos (até 60 por hora). Preço, foto e disponibilidade vêm
  da página pública desse link. Se o site recusar a sessão, para até um novo envio do login ou “Testar”.
- Fora do escopo: Amazon.

## Cupons (V28, 29/12/2026, pedido do cliente)

- Um cupom é uma linha de `offers` com `is_coupon`, sem preço, com compra mínima e validade. Assim usa as mesmas
  campanhas, filas, fixadas e histórico. As listas de ofertas só trazem produtos, salvo com `coupons=true`.
- **Texto:** se o modelo da campanha usa `{compra_minima}` ou `{validade}`, vale para os cupons; senão eles saem com
  `TemplateService.COUPON_BODY`, para uma campanha poder misturar produtos e cupons.
- **Validade:** `CouponExpirer` desativa os vencidos a cada 30 s e o envio confere de novo na hora. A validade é a que o
  cliente informou: não há como confirmar na loja se o cupom ainda vale. O link não é conferido como produto.

## Crescimento dos grupos (V25, 29/12/2026, pedido do cliente)
- **Relatórios → Grupos**: participantes por dia, variação diária e comparação entre os grupos **ativos**; geral ou por grupo.
- `group_member_days` guarda a última contagem de cada dia. Um gatilho em `whatsapp_groups` registra toda leitura
  (a conferência das campanhas lê a cada 15 min). Não há histórico anterior à V25 nem de grupos desativados.
- A variação é o **saldo** do dia: 5 entradas e 5 saídas aparecem como 0. Para separar, seria preciso assinar
  `GROUP_PARTICIPANTS_UPDATE` na Evolution.
