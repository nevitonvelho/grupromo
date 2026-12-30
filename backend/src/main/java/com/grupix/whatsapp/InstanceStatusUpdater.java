package com.grupix.whatsapp;

import com.grupix.audit.AuditService;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Regras de transição de status compartilhadas entre ações do usuário, sincronização e webhooks.
 *
 * <p>Restrição/bloqueio do WhatsApp (código 403) leva o número a {@link InstanceStatus#RESTRICTED}:
 * o evento é auditado e as publicações desse número ficam pausadas. O sistema não tenta
 * contornar a restrição usando outro número.
 */
@Component
public class InstanceStatusUpdater {

    private static final Logger log = LoggerFactory.getLogger(InstanceStatusUpdater.class);

    /** Códigos de desconexão do WhatsApp Web (Baileys DisconnectReason). */
    static final int LOGGED_OUT = 401;
    static final int FORBIDDEN = 403;

    private final AuditService audit;
    private final ApplicationEventPublisher events;

    public InstanceStatusUpdater(AuditService audit, ApplicationEventPublisher events) {
        this.audit = audit;
        this.events = events;
    }

    public void apply(WhatsAppInstance instance, InstanceStatus status, String reason, Instant at) {
        InstanceStatus previous = instance.getStatus();
        if (instance.changeStatus(status, reason, at)) {
            Map<String, Object> details = new HashMap<>();
            details.put("from", previous.name());
            details.put("to", status.name());
            if (reason != null) {
                details.put("reason", reason);
            }
            audit.record(instance.getTenantId(), null, "WHATSAPP_STATUS_CHANGED", "whatsapp_instance",
                    instance.getId(), details);
            if (status == InstanceStatus.CONNECTED) {
                // Ao conectar, os grupos do número são buscados automaticamente (após o commit).
                events.publishEvent(new InstanceConnectedEvent(instance.getId()));
            }
            if (status == InstanceStatus.RESTRICTED) {
                events.publishEvent(new InstanceRestrictedEvent(instance.getTenantId(), instance.getId(),
                        instance.getDisplayName()));
                log.warn("Número {} restringido pelo WhatsApp; publicações pausadas", instance.getId());
            }
        }
    }

    /** Traduz o código de desconexão em status e mensagem compreensível para o cliente. */
    public void applyDisconnect(WhatsAppInstance instance, Integer reasonCode, Instant at) {
        if (reasonCode != null && reasonCode == FORBIDDEN) {
            apply(instance, InstanceStatus.RESTRICTED,
                    "O WhatsApp restringiu este número. As publicações dele foram pausadas.", at);
        } else if (reasonCode != null && reasonCode == LOGGED_OUT) {
            apply(instance, InstanceStatus.DISCONNECTED, "A sessão foi encerrada pelo celular.", at);
        } else {
            apply(instance, InstanceStatus.DISCONNECTED, "A conexão com o WhatsApp foi perdida.", at);
        }
    }

    void replaceWebhookSecret(WhatsAppInstance instance, String secretHash) {
        instance.webhookConfigured(secretHash, false);
    }
}
