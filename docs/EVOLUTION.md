# Integração com a Evolution API

A [Evolution API](https://doc.evolution-api.com/) (v2) é o serviço que mantém as conexões com o
WhatsApp. No Grupromo ela roda como container interno e **só é acessada pelo backend**.

## Configuração (Etapa 1 — concluída)

| Variável (.env) | Uso |
|---|---|
| `EVOLUTION_API_KEY` | Chave global (header `apikey`). Gere com `openssl rand -hex 32`. Não existe "obter" de terceiros: você mesmo define, e a Evolution passa a exigi-la. |
| `EVOLUTION_IMAGE_TAG` | Versão fixa da imagem (`v2.3.7`). Atualize conscientemente e rode os testes. |
| `EVOLUTION_DB_*` | Banco PostgreSQL dedicado da Evolution, isolado do banco do Grupromo. |

Configurações aplicadas no `docker-compose.yml`:

- Persistência em PostgreSQL próprio e cache em Redis (db 6, prefixo `evolution`).
- `DATABASE_SAVE_DATA_NEW_MESSAGE/CONTACTS/CHATS=false`: o Grupromo não armazena mensagens nem
  contatos dos clientes (minimização de dados — LGPD).
- `WEBHOOK_GLOBAL_ENABLED=false`: webhooks serão configurados por instância.
- `AUTHENTICATION_EXPOSE_IN_FETCH_INSTANCES=false`: tokens de instância não são devolvidos em listagens.
- Sem porta publicada no host. Em desenvolvimento, `docker-compose.dev.yml` expõe em `127.0.0.1:8085`.

No backend:

- `com.grupix.integration.evolution.EvolutionApiClient` — único ponto HTTP com a Evolution
  (timeouts de conexão/leitura configuráveis; a chave nunca é logada).
- `EvolutionHealthIndicator` — reporta disponibilidade em `/api/v1/system/status`.
  A indisponibilidade da Evolution deixa a plataforma `DEGRADED`, não `DOWN`.

Verificação manual (dentro da rede Docker):

```bash
docker compose exec evolution-api sh -c 'wget -qO- --header="apikey: $AUTHENTICATION_API_KEY" http://127.0.0.1:8080/instance/fetchInstances'
```

## Números de WhatsApp (Etapa 3 — concluída)

O cliente conecta o próprio número pelo painel do Grupromo (**WhatsApp → Adicionar número**); o
Evolution Manager não é usado pelo cliente e não fica exposto.

| Operação do painel | Grupromo | Evolution |
|---|---|---|
| Adicionar número | `POST /api/v1/whatsapp/instances` | `POST /instance/create` (`WHATSAPP-BAILEYS`, sem QR) + `POST /webhook/set/{nome}` |
| Exibir QR Code / reconectar | `POST …/{id}/connect` | `GET /instance/connect/{nome}` (recria a instância se tiver sumido) |
| Atualizar status | `POST …/{id}/sync` + webhook `CONNECTION_UPDATE` | `GET /instance/fetchInstances?instanceName=` |
| Desconectar | `POST …/{id}/disconnect` | `DELETE /instance/logout/{nome}` |
| Excluir | `DELETE …/{id}` | `DELETE /instance/logout` + `DELETE /instance/delete/{nome}` |

### Webhooks
- URL por número: `${EVOLUTION_WEBHOOK_BASE_URL}/webhooks/evolution/{id}` (rede interna; o
  nginx não encaminha `/webhooks`). Em dev com o backend fora do Docker, o perfil `dev` usa
  `http://host.docker.internal:8081`.
- Autenticação: header `X-Grupix-Webhook-Secret` com segredo aleatório por número.
  Sem header/segredo errado → 401; evento de outro número → 400; repetido → 200 `duplicate`.
- Eventos assinados: `CONNECTION_UPDATE`, `QRCODE_UPDATED`, `LOGOUT_INSTANCE`, `SEND_MESSAGE`,
  `GROUPS_UPSERT`, `GROUP_UPDATE` (`SEND_MESSAGE` será tratado na Etapa 5).

### Status
| Evolution | Grupromo |
|---|---|
| `open` | CONNECTED (telefone e nome do perfil atualizados) |
| `connecting` | CONNECTING |
| `close` com código 401 | DISCONNECTED ("sessão encerrada no celular") |
| `close` com código 403 | **RESTRICTED** — auditado; publicações pausadas; o sistema não tenta outro número |
| `close` durante a leitura do QR (ex.: 515) | ignorado, a menos que o número estivesse conectado |

## Grupos (Etapa 4)

| Gatilho | Evolution | Efeito no Grupromo |
|---|---|---|
| Número conecta (`CONNECTED`) | `GET /group/fetchAllGroups/{nome}?getParticipants=true` | busca automática, em segundo plano |
| Botão **Atualizar grupos** / primeira visita à tela | idem | `POST /api/v1/groups/sync` (202) |
| Webhook `groups.upsert` | — | grupo novo (número entrou) ou atualizado; papel do número se vier a lista de participantes |
| Webhook `group.update` | — | nome / "só admins" de grupos já conhecidos |

- A chamada leva ≈30 s para ~90 grupos (o WhatsApp consulta cada grupo); usa um cliente HTTP com
  tempo limite de 3 min e roda fora de transação. Uma busca por número por vez (marca no banco;
  considerada abandonada após 10 min).
- Comunidades (`isCommunity=true`) são ignoradas: não recebem mensagens. Os grupos de avisos da
  comunidade entram como grupos "só administradores".
- Dos participantes, só se usa quem é admin, para saber o papel do número. Os participantes vêm
  identificados por LID; o telefone está em `phoneNumber`. Nada sobre participantes é gravado,
  apenas a contagem.
- O número não aparece mais num grupo → vínculo `REMOVED`. O grupo e as preferências do
  cliente (ativo, favorito) são mantidos.
- Remoção ou promoção do número dentro de um grupo (`GROUP_PARTICIPANTS_UPDATE`) não é assinada:
  essas mudanças são captadas na próxima sincronização.

Envio (Etapa 5), sempre pelo worker, com o JID do grupo em `number`:
- `POST /message/sendText/{nome}` `{number, text, linkPreview: true}`;
- `POST /message/sendMedia/{nome}` `{number, mediatype: "image", mimetype, media (base64), fileName, caption}`.
A resposta traz `key.id`, guardado em `publications.wa_message_id`. Tempo limite de leitura: 3 min.
Status 4xx (exceto 401/404/408/429) é tratado como recusa definitiva; os demais, como falha técnica.

Links de grupos (Etapa 5.1):
- `POST /group/create/{nome}` `{subject, description?, participants[≥1], promoteParticipants: true}` —
  o WhatsApp exige ao menos um participante além do criador; a resposta é o metadado do grupo.
- `POST /group/updateSetting/{nome}?groupJid=` `{action: "announcement"}` (só admins enviam) e `{action: "locked"}`
  (só admins editam nome, foto e descrição).
- `POST /group/updateParticipant/{nome}?groupJid=` `{groupJid, action: "promote", participants: [telefone]}` — torna
  administrador; a resposta traz um `status` por participante. Com `action: "add"`, adiciona (403 = privacidade, 408 = saiu há pouco).
- `GET /group/acceptInviteCode/{nome}?inviteCode=` — o número entra no grupo pelo convite.
- `POST /baileys/sendNode/{nome}` `{stanza}` — quem pode convidar (`membersInvite`). São duas permissões sem rota própria:
  `member_add_mode` (iq `w:g2`) e `member_link_mode` (iq `w:mex`, com o id de consulta do WhatsApp Web, que pode mudar).
  A rota não devolve a resposta do WhatsApp, então recusas não são detectadas; a Evolution também não informa o valor atual.
- `POST /group/updateGroupSubject/{nome}?groupJid=` `{subject}` (renomear; exige admin).
- `POST /group/updateGroupDescription/{nome}?groupJid=` `{description}` (não aceita vazio).
- Alterações em grupos existentes são feitas pelo worker, um grupo por link a cada 5 s.
- `POST /group/updateGroupPicture/{nome}?groupJid=` `{image: base64}`.
- `GET /group/inviteCode/{nome}?groupJid=` → `{inviteCode, inviteUrl}` (exige admin).
- `GET /group/findGroupInfos/{nome}?groupJid=` → metadado com `size` (conferido a cada 30 s).
