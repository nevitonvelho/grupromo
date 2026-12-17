package com.grupix.whatsapp.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.shared.crypto.Tokens;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import com.grupix.whatsapp.WhatsAppInstanceService;
import io.swagger.v3.oas.annotations.Hidden;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recebe webhooks da Evolution API pela rede interna.
 *
 * <p>Autenticação: cada instância tem um segredo exclusivo, enviado pela Evolution no header
 * {@code X-Grupix-Webhook-Secret}; comparamos o hash em tempo constante. O payload também precisa
 * referenciar a instância correta. O conteúdo do payload nunca é logado (pode conter tokens).
 */
@Hidden
@RestController
public class EvolutionWebhookController {

    private static final Logger log = LoggerFactory.getLogger(EvolutionWebhookController.class);
    private static final int MAX_BODY_BYTES = 512 * 1024;

    private final WhatsAppInstanceRepository repository;
    private final EvolutionWebhookService service;
    private final ObjectMapper objectMapper;

    public EvolutionWebhookController(WhatsAppInstanceRepository repository, EvolutionWebhookService service,
                                      ObjectMapper objectMapper) {
        this.repository = repository;
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/webhooks/evolution/{instanceId}")
    public ResponseEntity<Map<String, String>> receive(
            @PathVariable UUID instanceId,
            @RequestHeader(name = WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, required = false) String secret,
            @RequestBody byte[] body) {

        WhatsAppInstance instance = repository.findById(instanceId).orElse(null);
        if (instance == null || secret == null
                || !Tokens.constantTimeEquals(Tokens.sha256Hex(secret), instance.getWebhookSecretHash())) {
            log.warn("Webhook da Evolution rejeitado: credencial inválida");
            return ResponseEntity.status(401).body(Map.of("result", "unauthorized"));
        }
        if (body.length > MAX_BODY_BYTES) {
            // Eventos grandes (ex.: mídia) não são usados nesta etapa.
            return ResponseEntity.ok(Map.of("result", "ignored"));
        }

        JsonNode event;
        try {
            event = objectMapper.readTree(body);
        } catch (IOException ex) {
            return ResponseEntity.badRequest().body(Map.of("result", "invalid-json"));
        }
        if (event == null || !instance.getEvolutionName().equals(event.path("instance").asText())) {
            return ResponseEntity.badRequest().body(Map.of("result", "instance-mismatch"));
        }
        if (!service.markFirstDelivery(instanceId, Tokens.sha256Hex(body))) {
            return ResponseEntity.ok(Map.of("result", "duplicate"));
        }
        EvolutionWebhookService.Outcome outcome = service.handle(instance, event);
        return ResponseEntity.ok(Map.of("result", outcome.name().toLowerCase()));
    }
}
