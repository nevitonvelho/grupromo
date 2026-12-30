package com.grupix.integration.evolution;

import com.fasterxml.jackson.databind.JsonNode;
import com.grupix.integration.evolution.EvolutionModels.ConnectResult;
import com.grupix.integration.evolution.EvolutionModels.ConnectionState;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.integration.evolution.EvolutionModels.GroupMembers;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import com.grupix.integration.evolution.EvolutionModels.InstanceInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Único ponto de comunicação HTTP com a Evolution API (v2.3.x).
 *
 * <p>Nenhum controller ou serviço de negócio chama a Evolution diretamente. Erros são
 * convertidos em {@link EvolutionException}; a API key e os corpos de resposta nunca são logados
 * (podem conter tokens e QR Codes).
 */
@Component
public class EvolutionApiClient {

    private static final Logger log = LoggerFactory.getLogger(EvolutionApiClient.class);
    static final String API_KEY_HEADER = "apikey";
    /** Consulta WAWebMexUpdateGroupPropertyJobMutation do WhatsApp Web; o número pode mudar em versões novas. */
    static final String UPDATE_GROUP_PROPERTY_QUERY = "9418211574894172";

    /** Eventos assinados por instância. */
    public static final List<String> WEBHOOK_EVENTS = List.of(
            "CONNECTION_UPDATE", "QRCODE_UPDATED", "LOGOUT_INSTANCE",
            "SEND_MESSAGE", "GROUPS_UPSERT", "GROUP_UPDATE");

    /**
     * Listar grupos com participantes é lento no WhatsApp (≈30 s para ~90 grupos); essa chamada
     * usa um cliente com tempo limite próprio e só é feita em segundo plano.
     */
    static final Duration GROUPS_READ_TIMEOUT = Duration.ofMinutes(3);

    private final EvolutionProperties properties;
    private final RestClient restClient;
    private final RestClient slowClient;

    @Autowired
    public EvolutionApiClient(EvolutionProperties properties, RestClient.Builder builder) {
        this(properties,
                builder.clone().requestFactory(requestFactory(properties.connectTimeout(), properties.readTimeout())),
                builder.clone().requestFactory(requestFactory(properties.connectTimeout(), GROUPS_READ_TIMEOUT)));
    }

    /** Usa o builder como recebido (testes de contrato ligam um servidor simulado a ele). */
    EvolutionApiClient(EvolutionProperties properties, RestClient.Builder configuredBuilder, boolean ignored) {
        this(properties, configuredBuilder, configuredBuilder);
    }

    private EvolutionApiClient(EvolutionProperties properties, RestClient.Builder fast, RestClient.Builder slow) {
        this.properties = properties;
        this.restClient = configure(fast, properties).build();
        this.slowClient = configure(slow, properties).build();
    }

    private static RestClient.Builder configure(RestClient.Builder builder, EvolutionProperties properties) {
        return builder
                .baseUrl(properties.baseUrl() == null ? "" : properties.baseUrl())
                .defaultHeader(API_KEY_HEADER, properties.apiKey() == null ? "" : properties.apiKey());
    }

    /** @return {@code true} se a Evolution API estiver configurada e respondendo. */
    public boolean isAvailable() {
        if (!properties.isConfigured()) {
            return false;
        }
        try {
            restClient.get().uri("/").retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException ex) {
            log.warn("Evolution API indisponível: {}", ex.getClass().getSimpleName());
            return false;
        }
    }

    /** Cria a instância sem gerar QR Code (ele é solicitado depois, sob demanda). */
    public void createInstance(String instanceName) {
        Map<String, Object> body = Map.of(
                "instanceName", instanceName,
                "integration", "WHATSAPP-BAILEYS",
                "qrcode", false);
        call("createInstance", () -> restClient.post().uri("/instance/create")
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity());
    }

    /** Configura o webhook da instância com um header de autenticação próprio. */
    public void setWebhook(String instanceName, String url, Map<String, String> headers) {
        setWebhook(instanceName, url, headers, false);
    }

    /** {@code messages}: envia também as mensagens recebidas (só para números que acompanham grupos). */
    public void setWebhook(String instanceName, String url, Map<String, String> headers, boolean messages) {
        Map<String, Object> webhook = new LinkedHashMap<>();
        webhook.put("enabled", true);
        webhook.put("url", url);
        webhook.put("headers", headers);
        webhook.put("byEvents", false);
        webhook.put("base64", false);
        webhook.put("events", messages
                ? Stream.concat(WEBHOOK_EVENTS.stream(), Stream.of("MESSAGES_UPSERT")).toList() : WEBHOOK_EVENTS);
        call("setWebhook", () -> restClient.post().uri("/webhook/set/{name}", instanceName)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("webhook", webhook))
                .retrieve().toBodilessEntity());
    }

    /** Solicita a conexão: devolve QR Code/código de pareamento, ou o estado se já estiver conectada. */
    public ConnectResult connect(String instanceName) {
        JsonNode json = call("connect", () -> restClient.get().uri("/instance/connect/{name}", instanceName)
                .retrieve().body(JsonNode.class));
        if (json == null) {
            throw new EvolutionException(0, "Resposta vazia ao solicitar conexão");
        }
        String base64 = text(json, "base64");
        String pairing = text(json, "pairingCode");
        if (base64 != null || pairing != null) {
            return new ConnectResult(base64, pairing, ConnectionState.CONNECTING);
        }
        return new ConnectResult(null, null, ConnectionState.parse(text(json.path("instance"), "state")));
    }

    /** Dados atuais da instância, ou vazio se ela não existir na Evolution. */
    public Optional<InstanceInfo> fetchInstance(String instanceName) {
        JsonNode json;
        try {
            json = call("fetchInstances", () -> restClient.get()
                    .uri(b -> b.path("/instance/fetchInstances").queryParam("instanceName", instanceName).build())
                    .retrieve().body(JsonNode.class));
        } catch (EvolutionException ex) {
            if (ex.isNotFound()) {
                return Optional.empty();
            }
            throw ex;
        }
        if (json == null || !json.isArray()) {
            return Optional.empty();
        }
        for (JsonNode node : json) {
            if (instanceName.equals(text(node, "name"))) {
                JsonNode reason = node.get("disconnectionReasonCode");
                return Optional.of(new InstanceInfo(
                        ConnectionState.parse(text(node, "connectionStatus")),
                        text(node, "ownerJid"),
                        text(node, "profileName"),
                        reason != null && reason.isNumber() ? reason.asInt() : null));
            }
        }
        return Optional.empty();
    }

    /** Desconecta o WhatsApp da instância (a instância continua existindo). */
    public void logout(String instanceName) {
        call("logout", () -> restClient.delete().uri("/instance/logout/{name}", instanceName)
                .retrieve().toBodilessEntity());
    }

    /** Remove a instância da Evolution. Instância inexistente é tratada como sucesso. */
    public void deleteInstance(String instanceName) {
        try {
            call("deleteInstance", () -> restClient.delete().uri("/instance/delete/{name}", instanceName)
                    .retrieve().toBodilessEntity());
        } catch (EvolutionException ex) {
            if (!ex.isNotFound()) {
                throw ex;
            }
        }
    }

    /**
     * Grupos de que o número participa. Comunidades (o "contêiner" que agrupa grupos) são omitidas,
     * pois não recebem mensagens. Dos participantes guardamos apenas quem é administrador: é o
     * necessário para saber se o número pode publicar em grupos fechados a admins.
     */
    public List<GroupInfo> fetchGroups(String instanceName) {
        JsonNode json = call("fetchAllGroups", () -> slowClient.get()
                .uri(b -> b.path("/group/fetchAllGroups/{name}").queryParam("getParticipants", "true").build(instanceName))
                .retrieve().body(JsonNode.class));
        if (json == null || !json.isArray()) {
            throw new EvolutionException(0, "Resposta inesperada ao listar grupos");
        }
        List<GroupInfo> groups = new ArrayList<>(json.size());
        for (JsonNode node : json) {
            GroupInfo group = parseGroup(node, true);
            if (group != null) {
                groups.add(group);
            }
        }
        return groups;
    }

    /**
     * Converte o metadado de um grupo (lista completa ou webhook) no modelo do Grupromo.
     * Devolve {@code null} para itens que não são grupos publicáveis (comunidades, JIDs inválidos).
     */
    public static GroupInfo parseGroup(JsonNode node, boolean withParticipants) {
        String jid = text(node, "id");
        if (jid == null || !jid.endsWith("@g.us") || node.path("isCommunity").asBoolean(false)) {
            return null;
        }
        Map<String, GroupRole> admins = null;
        if (withParticipants && node.path("participants").isArray()) {
            admins = new HashMap<>();
            for (JsonNode p : node.path("participants")) {
                GroupRole role = GroupRole.parse(text(p, "admin"));
                if (role == GroupRole.MEMBER) {
                    continue;
                }
                // Participantes podem vir identificados por LID; o telefone vem em "phoneNumber".
                for (String field : List.of("phoneNumber", "id")) {
                    String value = text(p, field);
                    if (value != null && value.endsWith("@s.whatsapp.net")) {
                        admins.put(EvolutionModels.phoneFromJid(value), role);
                    }
                }
            }
        }
        JsonNode size = node.get("size");
        JsonNode announce = node.get("announce");
        Integer count = size != null && size.isNumber() ? Integer.valueOf(size.asInt())
                : node.path("participants").isArray() ? Integer.valueOf(node.path("participants").size()) : null;
        return new GroupInfo(jid, text(node, "subject"), count,
                announce != null && announce.isBoolean() ? announce.asBoolean() : null,
                admins);
    }

    /**
     * Cria um grupo. O WhatsApp exige ao menos um participante além do número que cria (telefones só
     * com dígitos); com {@code promote}, os participantes viram administradores.
     */
    public GroupInfo createGroup(String instanceName, String subject, String description, List<String> participants,
                                 boolean promote) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("subject", subject);
        if (description != null && !description.isBlank()) {
            body.put("description", description);
        }
        body.put("participants", participants);
        body.put("promoteParticipants", promote);
        JsonNode json = call("createGroup", () -> slowClient.post().uri("/group/create/{name}", instanceName)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
        GroupInfo info = json == null ? null : parseGroup(json, true);
        if (info == null) {
            throw new EvolutionException(0, "Resposta inesperada ao criar grupo");
        }
        return info;
    }

    /** Só administradores enviam mensagens ({@code true}) ou todos ({@code false}). */
    public void setGroupAnnouncement(String instanceName, String groupJid, boolean onlyAdmins) {
        updateSetting(instanceName, groupJid, onlyAdmins ? "announcement" : "not_announcement");
    }

    /** Só administradores editam nome, foto e descrição ({@code true}) ou todos ({@code false}). */
    public void setGroupLocked(String instanceName, String groupJid, boolean onlyAdmins) {
        updateSetting(instanceName, groupJid, onlyAdmins ? "locked" : "unlocked");
    }

    /**
     * Quem adiciona pessoas e compartilha o convite: qualquer participante ({@code true}) ou só
     * administradores. No WhatsApp são duas permissões e a Evolution não tem rota para elas, então vão
     * como comandos brutos. A resposta do WhatsApp não volta por essa rota: sucesso aqui significa
     * apenas "enviado".
     */
    public void setGroupMembersInvite(String instanceName, String groupJid, boolean everyone) {
        sendIq(instanceName, "set", "w:g2", groupJid, Map.of("tag", "member_add_mode", "attrs", Map.of(),
                "content", everyone ? "all_member_add" : "admin_add"));
        // O "@" vai escapado: o Baileys trata texto com "@" como um JID e corromperia o JSON.
        String query = "{\"variables\":{\"group_id\":\"" + groupJid.replace("@", "\\u0040")
                + "\",\"update\":{\"member_link_mode\":\"" + (everyone ? "ALL_MEMBER_LINK" : "ADMIN_LINK") + "\"}}}";
        sendIq(instanceName, "get", "w:mex", "@s.whatsapp.net", Map.of("tag", "query",
                "attrs", Map.of("query_id", UPDATE_GROUP_PROPERTY_QUERY), "content", query));
    }

    private void sendIq(String instanceName, String type, String namespace, String to, Map<String, Object> content) {
        Map<String, Object> stanza = Map.of("tag", "iq",
                "attrs", Map.of("id", "gx-" + UUID.randomUUID(), "type", type, "xmlns", namespace, "to", to),
                "content", List.of(content));
        call("sendNode", () -> restClient.post().uri("/baileys/sendNode/{name}", instanceName)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("stanza", stanza)).retrieve().toBodilessEntity());
    }

    private void updateSetting(String instanceName, String groupJid, String action) {
        Map<String, Object> body = Map.of("groupJid", groupJid, "action", action);
        call("updateSetting", () -> restClient.post()
                .uri(b -> b.path("/group/updateSetting/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity());
    }

    /** Torna administrador um participante (telefone só com dígitos); exige que o número {@code instanceName} seja admin. */
    public void promoteToAdmin(String instanceName, String groupJid, String phone) {
        int status = updateParticipant(instanceName, groupJid, "promote", phone);
        if (status != 200) {
            throw new EvolutionException(status, "promoção recusada");
        }
    }

    /**
     * Adiciona um número ao grupo; exige que {@code instanceName} seja admin.
     *
     * @return resposta do WhatsApp para o número: 200 adicionado, 409 já participa, 403 a privacidade dele não
     *         permite, 408 saiu há pouco (nos dois últimos, só entra por convite)
     */
    public int addParticipant(String instanceName, String groupJid, String phone) {
        return updateParticipant(instanceName, groupJid, "add", phone);
    }

    /** O número {@code instanceName} entra no grupo pelo código do convite. */
    public void acceptInvite(String instanceName, String inviteCode) {
        call("acceptInviteCode", () -> restClient.get()
                .uri(b -> b.path("/group/acceptInviteCode/{name}").queryParam("inviteCode", inviteCode).build(instanceName))
                .retrieve().toBodilessEntity());
    }

    private int updateParticipant(String instanceName, String groupJid, String action, String phone) {
        Map<String, Object> body = Map.of("groupJid", groupJid, "action", action, "participants", List.of(phone));
        JsonNode json = call("updateParticipant", () -> restClient.post()
                .uri(b -> b.path("/group/updateParticipant/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
        // O WhatsApp responde por participante: a chamada pode dar certo e a alteração não.
        JsonNode results = json == null ? null : json.get("updateParticipants");
        if (results != null && results.isArray()) {
            for (JsonNode r : results) {
                int status = r.path("status").asInt(200);
                if (status != 200) {
                    return status;
                }
            }
        }
        return 200;
    }

    /** Troca o nome do grupo; exige que o número seja admin. */
    public void setGroupSubject(String instanceName, String groupJid, String subject) {
        Map<String, Object> body = Map.of("groupJid", groupJid, "subject", subject);
        call("updateGroupSubject", () -> restClient.post()
                .uri(b -> b.path("/group/updateGroupSubject/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity());
    }

    /** Troca a descrição do grupo; a Evolution recusa texto vazio. */
    public void setGroupDescription(String instanceName, String groupJid, String description) {
        Map<String, Object> body = Map.of("groupJid", groupJid, "description", description);
        call("updateGroupDescription", () -> restClient.post()
                .uri(b -> b.path("/group/updateGroupDescription/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity());
    }

    public void setGroupPicture(String instanceName, String groupJid, byte[] image) {
        Map<String, Object> body = Map.of("image", java.util.Base64.getEncoder().encodeToString(image));
        call("updateGroupPicture", () -> slowClient.post()
                .uri(b -> b.path("/group/updateGroupPicture/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity());
    }

    /** Código do convite (o link é https://chat.whatsapp.com/{código}); exige que o número seja admin. */
    public String inviteCode(String instanceName, String groupJid) {
        JsonNode json = call("inviteCode", () -> restClient.get()
                .uri(b -> b.path("/group/inviteCode/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .retrieve().body(JsonNode.class));
        String code = text(json, "inviteCode");
        if (code == null) {
            throw new EvolutionException(0, "Resposta sem código de convite");
        }
        return code;
    }

    /** Metadados atuais de um grupo (inclui o total de participantes). */
    public GroupInfo groupInfo(String instanceName, String groupJid) {
        JsonNode json = call("findGroupInfos", () -> restClient.get()
                .uri(b -> b.path("/group/findGroupInfos/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .retrieve().body(JsonNode.class));
        GroupInfo info = json == null ? null : parseGroup(json, true);
        if (info == null) {
            throw new EvolutionException(0, "Resposta inesperada ao consultar grupo");
        }
        return info;
    }

    /** Quem participa do grupo agora, com o papel de cada um. */
    public GroupMembers groupMembers(String instanceName, String groupJid) {
        JsonNode json = call("findGroupInfos", () -> restClient.get()
                .uri(b -> b.path("/group/findGroupInfos/{name}").queryParam("groupJid", groupJid).build(instanceName))
                .retrieve().body(JsonNode.class));
        JsonNode participants = json == null ? null : json.get("participants");
        if (participants == null || !participants.isArray() || participants.isEmpty()) {
            throw new EvolutionException(0, "Resposta sem participantes ao consultar grupo");
        }
        Map<String, GroupRole> roles = new HashMap<>();
        boolean complete = true;
        for (JsonNode p : participants) {
            String phone = null;
            // Participantes podem vir identificados por LID; o telefone vem em "phoneNumber".
            for (String field : List.of("phoneNumber", "id")) {
                String value = text(p, field);
                if (phone == null && value != null && value.endsWith("@s.whatsapp.net")) {
                    phone = EvolutionModels.phoneFromJid(value);
                }
            }
            if (phone == null) {
                complete = false;
            } else {
                roles.put(phone, GroupRole.parse(text(p, "admin")));
            }
        }
        return new GroupMembers(roles, complete, participants.size());
    }

    /**
     * Envia texto a um chat ou grupo ({@code to} = JID, ex.: 1203...@g.us).
     *
     * @return identificador da mensagem no WhatsApp (pode ser nulo)
     */
    public String sendText(String instanceName, String to, String text) {
        Map<String, Object> body = Map.of("number", to, "text", text, "linkPreview", true);
        JsonNode json = call("sendText", () -> slowClient.post().uri("/message/sendText/{name}", instanceName)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
        return messageId(json);
    }

    /** Envia uma imagem (conteúdo em base64, sem URL pública) com legenda. */
    public String sendImage(String instanceName, String to, byte[] image, String mimeType, String fileName,
                            String caption) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("number", to);
        body.put("mediatype", "image");
        body.put("mimetype", mimeType);
        body.put("media", java.util.Base64.getEncoder().encodeToString(image));
        body.put("fileName", fileName);
        body.put("caption", caption);
        JsonNode json = call("sendMedia", () -> slowClient.post().uri("/message/sendMedia/{name}", instanceName)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
        return messageId(json);
    }

    private static String messageId(JsonNode json) {
        return json == null ? null : text(json.path("key"), "id");
    }

    public String webhookUrl(String instanceId) {
        return properties.webhookBaseUrl() + "/webhooks/evolution/" + instanceId;
    }

    private <T> T call(String operation, Supplier<T> request) {
        if (!properties.isConfigured()) {
            throw new EvolutionException(0, "Evolution API não configurada");
        }
        try {
            return request.get();
        } catch (RestClientResponseException ex) {
            log.warn("Evolution API {} falhou com HTTP {}", operation, ex.getStatusCode().value());
            throw new EvolutionException(ex.getStatusCode().value(), operation + " falhou");
        } catch (RestClientException ex) {
            log.warn("Evolution API {} sem resposta: {}", operation, ex.getClass().getSimpleName());
            throw new EvolutionException(0, operation + " sem resposta");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }

    private static ClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
