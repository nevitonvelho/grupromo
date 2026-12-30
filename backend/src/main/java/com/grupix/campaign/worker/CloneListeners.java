package com.grupix.campaign.worker;

import com.grupix.shared.error.BusinessException;
import com.grupix.whatsapp.WhatsAppInstanceService;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Liga o recebimento de mensagens só nos números que acompanham grupos de clonagens ativas (um por grupo) e desliga
 * quando não é mais preciso.
 */
@Component
@WorkerRole
public class CloneListeners {

    private static final Logger log = LoggerFactory.getLogger(CloneListeners.class);

    private final JdbcTemplate jdbc;
    private final WhatsAppInstanceService instances;

    public CloneListeners(JdbcTemplate jdbc, WhatsAppInstanceService instances) {
        this.jdbc = jdbc;
        this.instances = instances;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT20S")
    public void tick() {
        Set<UUID> wanted = new HashSet<>(jdbc.queryForList("""
                SELECT DISTINCT ON (cs.group_id) i.id FROM campaigns c
                  JOIN campaign_sources cs ON cs.campaign_id = c.id
                  JOIN group_senders s ON s.group_id = cs.group_id AND s.status = 'ACTIVE'
                  JOIN whatsapp_instances i ON i.id = s.instance_id AND i.status = 'CONNECTED'
                 WHERE c.status = 'ACTIVE' AND c.schedule_type = 'CLONE'
                 ORDER BY cs.group_id, i.listens_messages DESC, s.priority, i.id""", UUID.class));
        List<UUID> current = jdbc.queryForList(
                "SELECT id FROM whatsapp_instances WHERE listens_messages AND status = 'CONNECTED'", UUID.class);
        wanted.stream().filter(id -> !current.contains(id)).forEach(id -> set(id, true));
        current.stream().filter(id -> !wanted.contains(id)).forEach(id -> set(id, false));
    }

    private void set(UUID instanceId, boolean listen) {
        try {
            instances.listenMessages(instanceId, listen);
            log.info("Número {}: recebimento de mensagens {}", instanceId, listen ? "ligado" : "desligado");
        } catch (BusinessException ex) {
            log.warn("Número {}: recebimento de mensagens não alterado ({})", instanceId, ex.getCode());
        }
    }
}
