package com.grupix.campaign;

import com.fasterxml.jackson.databind.JsonNode;
import com.grupix.store.ProductLinkFinder;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Mensagens recebidas pelos números que acompanham grupos. Só interessam as dos grupos escolhidos como fonte numa
 * clonagem ativa, e delas só o link da loja: texto, autor e as demais conversas são descartados sem registro.
 */
@Service
public class CloneIntake {

    /** Ao reconectar, o WhatsApp entrega mensagens antigas: ofertas velhas não interessam. */
    private static final Duration MAX_AGE = Duration.ofMinutes(15);
    private static final List<String> WRAPPERS = List.of("ephemeralMessage", "viewOnceMessage", "viewOnceMessageV2",
            "documentWithCaptionMessage");

    private final JdbcTemplate jdbc;

    public CloneIntake(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Devolve quantos links foram guardados para análise. */
    public int receive(UUID tenantId, JsonNode data) {
        int saved = 0;
        for (JsonNode message : data.isArray() ? data : List.of(data)) {
            String jid = message.at("/key/remoteJid").asText("");
            if (!jid.endsWith("@g.us") || message.at("/key/fromMe").asBoolean(false) || isOld(message)) {
                continue;
            }
            List<String> links = ProductLinkFinder.find(text(message.path("message")));
            for (String link : links) {
                saved += jdbc.update("""
                        INSERT INTO clone_links (campaign_id, link)
                        SELECT c.id, ? FROM campaigns c
                          JOIN campaign_sources s ON s.campaign_id = c.id
                          JOIN whatsapp_groups g ON g.id = s.group_id
                         WHERE c.tenant_id = ? AND g.jid = ? AND c.status = 'ACTIVE' AND c.schedule_type = 'CLONE'
                        ON CONFLICT DO NOTHING""", link, tenantId, jid);
            }
        }
        return saved;
    }

    private static boolean isOld(JsonNode message) {
        long seconds = message.path("messageTimestamp").asLong(0);
        return seconds > 0 && Instant.ofEpochSecond(seconds).isBefore(Instant.now().minus(MAX_AGE));
    }

    /** Texto ou legenda; a mensagem respondida (contextInfo) não conta. */
    private static String text(JsonNode content) {
        for (String wrapper : WRAPPERS) {
            if (content.path(wrapper).has("message")) {
                return text(content.path(wrapper).path("message"));
            }
        }
        return String.join("\n", content.path("conversation").asText(""),
                content.at("/extendedTextMessage/text").asText(""), content.at("/imageMessage/caption").asText(""),
                content.at("/videoMessage/caption").asText(""), content.at("/documentMessage/caption").asText(""));
    }
}
