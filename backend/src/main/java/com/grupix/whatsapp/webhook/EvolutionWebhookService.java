package com.grupix.whatsapp.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.grupix.group.GroupSyncService;
import com.grupix.integration.evolution.EvolutionModels;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.InstanceStatusUpdater;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Processa eventos de webhook da Evolution API.
 *
 * <p>Idempotência: o hash do corpo do evento é registrado no Redis por 24 h; entregas repetidas
 * são ignoradas. Eventos de grupos atualizam a lista de grupos; mensagens serão tratadas na Etapa 5.
 */
@Service
public class EvolutionWebhookService {

    private static final Logger log = LoggerFactory.getLogger(EvolutionWebhookService.class);
    static final Duration DEDUP_TTL = Duration.ofHours(24);

    public enum Outcome { PROCESSED, DUPLICATE, IGNORED }

    private final WhatsAppInstanceRepository repository;
    private final InstanceStatusUpdater statusUpdater;
    private final StringRedisTemplate redis;
    private final GroupSyncService groupSync;
    private final com.grupix.campaign.CloneIntake cloneIntake;

    public EvolutionWebhookService(WhatsAppInstanceRepository repository, InstanceStatusUpdater statusUpdater,
                                   StringRedisTemplate redis, GroupSyncService groupSync,
                                   com.grupix.campaign.CloneIntake cloneIntake) {
        this.repository = repository;
        this.statusUpdater = statusUpdater;
        this.redis = redis;
        this.groupSync = groupSync;
        this.cloneIntake = cloneIntake;
    }

    /** Registra o evento como recebido; false se já tiver sido processado antes. */
    public boolean markFirstDelivery(UUID instanceId, String bodyHash) {
        Boolean first = redis.opsForValue().setIfAbsent("evo:wh:" + instanceId + ":" + bodyHash, "1", DEDUP_TTL);
        return Boolean.TRUE.equals(first);
    }

    @Transactional
    public Outcome handle(WhatsAppInstance instanceRef, JsonNode event) {
        if (normalize(event.path("event").asText("")).equals("messages.upsert")) {
            // Muito frequentes e sem efeito no número: não bloqueiam a linha.
            return cloneIntake.receive(instanceRef.getTenantId(), event.path("data")) > 0 ? Outcome.PROCESSED : Outcome.IGNORED;
        }
        // Bloqueia a linha: se o número estiver sendo excluído, espera e então o encontra ausente.
        WhatsAppInstance instance = repository.findByIdForUpdate(instanceRef.getId()).orElse(null);
        if (instance == null) {
            return Outcome.IGNORED;
        }
        String type = normalize(event.path("event").asText(""));
        JsonNode data = event.path("data");
        Instant now = Instant.now();

        switch (type) {
            case "connection.update" -> {
                String state = data.path("state").asText("");
                switch (EvolutionModels.ConnectionState.parse(state)) {
                    case OPEN -> {
                        instance.updateProfile(EvolutionModels.phoneFromJid(data.path("wuid").asText(null)),
                                emptyToNull(data.path("profileName").asText(null)));
                        statusUpdater.apply(instance, InstanceStatus.CONNECTED, null, now);
                    }
                    case CONNECTING -> {
                        if (instance.getStatus() == InstanceStatus.CONNECTED) {
                            statusUpdater.apply(instance, InstanceStatus.CONNECTING, "Reconectando…", now);
                        }
                    }
                    case CLOSE -> {
                        JsonNode reason = data.get("statusReason");
                        Integer code = reason != null && reason.isNumber() ? reason.asInt() : null;
                        // Durante a leitura do QR Code o WhatsApp encerra e reabre a conexão (ex.: 515);
                        // só tratamos como desconexão números que estavam conectados, ou restrições.
                        if (instance.getStatus() == InstanceStatus.CONNECTED || (code != null && code == 403)
                                || (code != null && code == 401)) {
                            statusUpdater.applyDisconnect(instance, code, now);
                        }
                    }
                    case UNKNOWN -> { }
                }
                return Outcome.PROCESSED;
            }
            case "logout.instance" -> {
                statusUpdater.apply(instance, InstanceStatus.DISCONNECTED, "A sessão foi encerrada.", now);
                return Outcome.PROCESSED;
            }
            case "groups.upsert", "group.update", "groups.update" -> {
                groupSync.applyWebhook(instance, type.equals("groups.update") ? "group.update" : type, data);
                return Outcome.PROCESSED;
            }
            case "qrcode.updated" -> {
                // O QR Code é obtido sob demanda pelo painel; não armazenamos.
                return Outcome.IGNORED;
            }
            default -> {
                log.debug("Evento de webhook '{}' ainda não tratado", type);
                return Outcome.IGNORED;
            }
        }
    }

    /** A Evolution envia "connection.update"; com byEvents pode vir "CONNECTION_UPDATE". */
    static String normalize(String event) {
        return event.trim().toLowerCase().replace('_', '.');
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
