package com.grupix.campaign.worker;

import com.grupix.audit.AuditService;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Torna administradores os números das campanhas ativas ou pausadas que ainda são participantes comuns nos grupos delas.
 * Quem promove é outro número conectado da mesma empresa que já administra o grupo; sem ele, nada é feito.
 * Quem ainda não está no grupo é colocado nele antes, pelo {@link CampaignGroupKeeper}.
 * Cada administrador promove no máximo um número por rodada, para não disparar muitas alterações seguidas.
 */
@Component
@WorkerRole
public class AdminPromoter {

    private static final Logger log = LoggerFactory.getLogger(AdminPromoter.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final EvolutionApiClient evolution;
    private final AuditService audit;

    public AdminPromoter(NamedParameterJdbcTemplate jdbc, EvolutionApiClient evolution, AuditService audit) {
        this.jdbc = jdbc;
        this.evolution = evolution;
        this.audit = audit;
    }

    private record Job(UUID senderId, UUID tenantId, UUID groupId, String jid, String groupName, String phone,
                       String number, int attempts, UUID adminId, String adminEvolutionName) {
    }

    @Scheduled(fixedDelayString = "PT20S", initialDelayString = "PT20S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    public void tick(Instant now) {
        Set<UUID> busyAdmins = new HashSet<>();
        for (Job job : pending(now)) {
            if (busyAdmins.add(job.adminId()) && claim(job, now)) {
                promote(job);
            }
        }
    }

    private List<Job> pending(Instant now) {
        return jdbc.query("""
                select s.id, s.tenant_id, s.group_id, s.promote_attempts, g.jid, g.name, i.phone_number, i.display_name,
                       a.id as admin_id, a.evolution_name
                  from group_senders s
                  join whatsapp_groups g on g.id = s.group_id and g.active
                  join whatsapp_instances i on i.id = s.instance_id and i.status = 'CONNECTED' and i.phone_number is not null
                  join lateral (select ai.id, ai.evolution_name
                                  from group_senders x join whatsapp_instances ai on ai.id = x.instance_id
                                 where x.group_id = s.group_id and x.tenant_id = s.tenant_id and x.status = 'ACTIVE'
                                   and x.role in ('ADMIN', 'SUPERADMIN') and ai.status = 'CONNECTED'
                                 order by x.priority limit 1) a on true
                 where s.status = 'ACTIVE' and s.role = 'MEMBER'
                   and (s.promote_next_at is null or s.promote_next_at <= :now)
                   and exists (select 1 from campaigns c
                                 join campaign_instances ci on ci.campaign_id = c.id and ci.instance_id = s.instance_id
                                where c.status in ('ACTIVE', 'PAUSED')
                                  and (exists (select 1 from campaign_groups cg
                                                where cg.campaign_id = c.id and cg.group_id = g.id)
                                    or exists (select 1 from campaign_links cl
                                                where cl.campaign_id = c.id and cl.link_id = g.link_id)))
                 order by s.promote_attempts, s.created_at limit 200""",
                new MapSqlParameterSource().addValue("now", Timestamp.from(now)),
                (rs, n) -> new Job(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                        rs.getObject("group_id", UUID.class), rs.getString("jid"), rs.getString("name"),
                        rs.getString("phone_number"), rs.getString("display_name"), rs.getInt("promote_attempts"),
                        rs.getObject("admin_id", UUID.class), rs.getString("evolution_name")));
    }

    /** 1, 4, 16, 64 min… e depois uma vez por dia: nunca desiste enquanto o número estiver na campanha. */
    static Duration retryIn(int attempts) {
        return attempts > 5 ? Duration.ofDays(1) : Duration.ofMinutes(1L << (2 * attempts));
    }

    /** Conta a tentativa antes de chamar o WhatsApp: se o worker cair, ela não se repete sem limite. */
    private boolean claim(Job job, Instant now) {
        return jdbc.update("""
                update group_senders set promote_attempts = promote_attempts + 1, promote_next_at = :next
                 where id = :id and role = 'MEMBER' and promote_attempts = :attempts""",
                new MapSqlParameterSource().addValue("id", job.senderId()).addValue("attempts", job.attempts())
                        .addValue("next", Timestamp.from(now.plus(retryIn(job.attempts()))))) == 1;
    }

    private void promote(Job job) {
        try {
            evolution.promoteToAdmin(job.adminEvolutionName(), job.jid(), job.phone());
        } catch (EvolutionException ex) {
            log.warn("Grupo {}: não foi possível tornar administrador o número da relação {}", job.groupId(), job.senderId());
            return;
        }
        jdbc.update("update group_senders set role = 'ADMIN', promote_attempts = 0, promote_next_at = null where id = :id",
                Map.of("id", job.senderId()));
        audit.record(job.tenantId(), null, "GROUP_NUMBER_PROMOTED", "whatsapp_group", job.groupId(),
                Map.of("group", job.groupName(), "instance", job.number()));
        log.info("Grupo {}: número promovido a administrador", job.groupId());
    }
}
