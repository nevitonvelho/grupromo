package com.grupix.campaign.worker;

import com.grupix.audit.AuditService;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupMembers;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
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
 * Confere no WhatsApp, o tempo todo, se os números das campanhas ativas ou pausadas estão nos grupos delas:
 * corrige o papel e a situação de cada número da empresa e coloca no grupo os que faltam. Um número da empresa que já
 * administra o grupo adiciona; se a privacidade do outro não permitir, ele entra pelo convite. Depois, o
 * {@link AdminPromoter} o torna administrador.
 *
 * <p>Só números conectados da própria empresa são adicionados, um por administrador a cada rodada.
 */
@Component
@WorkerRole
public class CampaignGroupKeeper {

    private static final Logger log = LoggerFactory.getLogger(CampaignGroupKeeper.class);
    private static final Duration CHECK_EVERY = Duration.ofMinutes(15);
    /** Ainda há o que fazer no grupo (outro número a adicionar, entrada pelo convite a confirmar). */
    private static final Duration CHECK_SOON = Duration.ofMinutes(1);

    private final NamedParameterJdbcTemplate jdbc;
    private final EvolutionApiClient evolution;
    private final AuditService audit;

    public CampaignGroupKeeper(NamedParameterJdbcTemplate jdbc, EvolutionApiClient evolution, AuditService audit) {
        this.jdbc = jdbc;
        this.evolution = evolution;
        this.audit = audit;
    }

    private record Target(UUID id, UUID tenantId, String jid, String name) {
    }

    private record Number(UUID id, String evolutionName, String phone, String name) {
    }

    @Scheduled(fixedDelayString = "PT20S", initialDelayString = "PT15S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    public void tick(Instant now) {
        Set<UUID> busyAdmins = new HashSet<>();
        for (Target group : due(now)) {
            if (claim(group, now)) {
                try {
                    check(group, busyAdmins, now);
                } catch (RuntimeException ex) {
                    log.error("Falha ao conferir os números do grupo {}", group.id(), ex);
                }
            }
        }
    }

    private List<Target> due(Instant now) {
        return jdbc.query("""
                select g.id, g.tenant_id, g.jid, g.name
                  from whatsapp_groups g
                 where g.active and (g.members_check_at is null or g.members_check_at <= :now)
                   and exists (select 1 from campaigns c
                                where c.tenant_id = g.tenant_id and c.status in ('ACTIVE', 'PAUSED')
                                  and (exists (select 1 from campaign_groups cg
                                                where cg.campaign_id = c.id and cg.group_id = g.id)
                                    or exists (select 1 from campaign_links cl
                                                where cl.campaign_id = c.id and cl.link_id = g.link_id)))
                   and exists (select 1 from group_senders s join whatsapp_instances i on i.id = s.instance_id
                                where s.group_id = g.id and s.status = 'ACTIVE' and s.role <> 'MEMBER'
                                  and i.status = 'CONNECTED')
                 order by g.members_check_at nulls first limit 20""",
                Map.of("now", Timestamp.from(now)),
                (rs, n) -> new Target(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                        rs.getString("jid"), rs.getString("name")));
    }

    private boolean claim(Target group, Instant now) {
        return jdbc.update("""
                update whatsapp_groups set members_check_at = :next
                 where id = :id and (members_check_at is null or members_check_at <= :now)""",
                new MapSqlParameterSource("id", group.id()).addValue("now", Timestamp.from(now))
                        .addValue("next", Timestamp.from(now.plus(CHECK_EVERY)))) == 1;
    }

    private void check(Target group, Set<UUID> busyAdmins, Instant now) {
        List<Number> admins = admins(group);
        GroupMembers members = fetch(group, admins);
        if (members == null) {
            return;
        }
        saveRoles(group, members, now);
        if (!members.complete()) {
            log.warn("Grupo {}: há participantes sem telefone identificado; nenhum número será adicionado", group.id());
            return;
        }
        // O papel vem da resposta do WhatsApp: o do banco pode estar desatualizado.
        Number admin = admins.stream().filter(a -> a.phone() != null
                && members.rolesByPhone().getOrDefault(a.phone(), GroupRole.MEMBER) != GroupRole.MEMBER)
                .findFirst().orElse(null);
        List<Number> missing = admin == null ? List.of() : waitingToJoin(group, now).stream()
                .filter(n -> !members.rolesByPhone().containsKey(n.phone())).toList();
        if (missing.isEmpty()) {
            return;
        }
        boolean confirm = false;
        if (busyAdmins.add(admin.id())) {
            countAttempt(group, missing.getFirst(), now);
            confirm = join(group, admin, missing.getFirst(), now);
            if (!confirm && missing.size() == 1) {
                return;
            }
        }
        jdbc.update("update whatsapp_groups set members_check_at = :next where id = :id",
                Map.of("id", group.id(), "next", Timestamp.from(now.plus(CHECK_SOON))));
    }

    private GroupMembers fetch(Target group, List<Number> admins) {
        for (Number admin : admins) {
            try {
                return evolution.groupMembers(admin.evolutionName(), group.jid());
            } catch (EvolutionException ex) {
                log.warn("Grupo {}: não foi possível consultar os participantes pelo número {}", group.id(), admin.id());
            }
        }
        return null;
    }

    /** Números conectados que administram o grupo, conforme a última conferência. */
    private List<Number> admins(Target group) {
        return jdbc.query("""
                select i.id, i.evolution_name, i.phone_number, i.display_name
                  from group_senders s join whatsapp_instances i on i.id = s.instance_id
                 where s.group_id = :group and s.status = 'ACTIVE' and s.role <> 'MEMBER' and i.status = 'CONNECTED'
                 order by s.priority""", Map.of("group", group.id()), (rs, n) -> number(rs));
    }

    /** Números conectados das campanhas do grupo cuja tentativa de entrada já pode ser feita. */
    private List<Number> waitingToJoin(Target group, Instant now) {
        return jdbc.query("""
                select i.id, i.evolution_name, i.phone_number, i.display_name
                  from whatsapp_instances i
                  left join group_join_attempts j on j.instance_id = i.id and j.group_id = :group
                 where i.tenant_id = :tenant and i.status = 'CONNECTED' and i.phone_number is not null
                   and (j.next_at is null or j.next_at <= :now)
                   and exists (select 1 from campaigns c
                                 join campaign_instances ci on ci.campaign_id = c.id and ci.instance_id = i.id
                                 join whatsapp_groups g on g.id = :group
                                where c.status in ('ACTIVE', 'PAUSED')
                                  and (exists (select 1 from campaign_groups cg
                                                where cg.campaign_id = c.id and cg.group_id = g.id)
                                    or exists (select 1 from campaign_links cl
                                                where cl.campaign_id = c.id and cl.link_id = g.link_id)))
                 order by coalesce(j.attempts, 0), i.created_at""",
                new MapSqlParameterSource("group", group.id()).addValue("tenant", group.tenantId())
                        .addValue("now", Timestamp.from(now)), (rs, n) -> number(rs));
    }

    private static Number number(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Number(rs.getObject("id", UUID.class), rs.getString("evolution_name"), rs.getString("phone_number"),
                rs.getString("display_name"));
    }

    /** Grava o que o WhatsApp informou sobre os números da empresa neste grupo. */
    private void saveRoles(Target group, GroupMembers members, Instant now) {
        jdbc.update("update whatsapp_groups set participants_count = :size where id = :id",
                Map.of("id", group.id(), "size", members.size()));
        List<Number> numbers = jdbc.query("""
                select id, evolution_name, phone_number, display_name from whatsapp_instances
                 where tenant_id = :tenant and phone_number is not null""",
                Map.of("tenant", group.tenantId()), (rs, n) -> number(rs));
        for (Number number : numbers) {
            GroupRole role = members.rolesByPhone().get(number.phone());
            if (role != null) {
                saveMember(group, number, role, now);
            } else if (members.complete()) {
                jdbc.update("""
                        update group_senders set status = 'REMOVED'
                         where group_id = :group and instance_id = :instance and status = 'ACTIVE'""",
                        Map.of("group", group.id(), "instance", number.id()));
            }
        }
    }

    private void saveMember(Target group, Number number, GroupRole role, Instant now) {
        jdbc.update("""
                insert into group_senders (id, tenant_id, group_id, instance_id, role, status, priority, last_seen_at)
                values (:id, :tenant, :group, :instance, :role, 'ACTIVE',
                        (select coalesce(max(priority), 0) + 1 from group_senders where group_id = :group), :now)
                on conflict (group_id, instance_id)
                do update set role = excluded.role, status = 'ACTIVE', last_seen_at = excluded.last_seen_at""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("tenant", group.tenantId())
                        .addValue("group", group.id()).addValue("instance", number.id()).addValue("role", role.name())
                        .addValue("now", Timestamp.from(now)));
    }

    /**
     * Conta a tentativa antes de chamar o WhatsApp. A contagem não zera quando dá certo: se alguém retirar o número do
     * grupo várias vezes, o intervalo cresce até um dia. Salvar a campanha recomeça.
     */
    private void countAttempt(Target group, Number number, Instant now) {
        Integer attempts = jdbc.query("select attempts from group_join_attempts where group_id = :group and instance_id = :instance",
                Map.of("group", group.id(), "instance", number.id()), rs -> rs.next() ? rs.getInt(1) : 0);
        jdbc.update("""
                insert into group_join_attempts (group_id, instance_id, attempts, next_at)
                values (:group, :instance, 1, :next)
                on conflict (group_id, instance_id)
                do update set attempts = group_join_attempts.attempts + 1, next_at = excluded.next_at""",
                Map.of("group", group.id(), "instance", number.id(),
                        "next", Timestamp.from(now.plus(AdminPromoter.retryIn(attempts)))));
    }

    /** @return se o grupo precisa ser conferido de novo em breve */
    private boolean join(Target group, Number admin, Number number, Instant now) {
        try {
            int status = evolution.addParticipant(admin.evolutionName(), group.jid(), number.phone());
            if (status == 200) {
                saveMember(group, number, GroupRole.MEMBER, now);
                audit.record(group.tenantId(), null, "GROUP_NUMBER_ADDED", "whatsapp_group", group.id(),
                        Map.of("group", group.name(), "instance", number.name()));
                log.info("Grupo {}: número {} adicionado", group.id(), number.id());
                return false;
            }
            if (status == 403 || status == 408) {
                evolution.acceptInvite(number.evolutionName(), evolution.inviteCode(admin.evolutionName(), group.jid()));
                audit.record(group.tenantId(), null, "GROUP_NUMBER_INVITE_ACCEPTED", "whatsapp_group", group.id(),
                        Map.of("group", group.name(), "instance", number.name()));
                log.info("Grupo {}: número {} usou o convite", group.id(), number.id());
                return true; // pode depender de aprovação: a próxima conferência confirma
            }
            log.warn("Grupo {}: o WhatsApp não adicionou o número {} (status {})", group.id(), number.id(), status);
            return true;
        } catch (EvolutionException ex) {
            log.warn("Grupo {}: não foi possível adicionar o número {}", group.id(), number.id());
            return true;
        }
    }
}
