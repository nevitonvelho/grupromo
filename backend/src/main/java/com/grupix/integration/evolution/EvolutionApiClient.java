package com.grupix.integration.evolution;

import com.fasterxml.jackson.databind.JsonNode;
import com.grupix.integration.evolution.EvolutionModels.ConnectResult;
import com.grupix.integration.evolution.EvolutionModels.ConnectionState;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import com.grupix.integration.evolution.EvolutionModels.InstanceInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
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
        Map<String, Object> webhook = new LinkedHashMap<>();
        webhook.put("enabled", true);
        webhook.put("url", url);
        webhook.put("headers", headers);
        webhook.put("byEvents", false);
        webhook.put("base64", false);
        webhook.put("events", WEBHOOK_EVENTS);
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
     * Converte o metadado de um grupo (lista completa ou webhook) no modelo do GRUPIX.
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
        return new GroupInfo(jid, text(node, "subject"),
                size != null && size.isNumber() ? size.asInt() : null,
                announce != null && announce.isBoolean() ? announce.asBoolean() : null,
                admins);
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
