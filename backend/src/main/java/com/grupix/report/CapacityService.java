package com.grupix.report;

import com.grupix.campaign.PublishingProperties;
import com.grupix.whatsapp.InstanceStatus;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Capacidade dos números: quanto cada um usa do limite, quantos são necessários para o movimento atual e quais
 * grupos ficariam sem publicar se um número caísse. O movimento é o do dia mais cheio dos últimos {@value #DAYS}.
 */
@Service
public class CapacityService {

    static final int DAYS = 7;
    /** Parte do limite diário que planejamos usar; o resto é folga para picos. */
    static final double TARGET = 0.8;
    private static final int MAX_GROUPS = 100;

    /** O número participa do grupo e pode enviar nele; o grupo recebe campanhas (preparados ainda não recebem). */
    private static final String CAN_SEND = """
            s.status = 'ACTIVE' and (not g.announce or s.role in ('ADMIN', 'SUPERADMIN'))""";
    private static final String RECEIVES = "g.active and g.link_state is distinct from 'PREPARED'";
    private static final String IN_CAMPAIGN = """
            exists (select 1 from campaign_instances ci join campaigns c on c.id = ci.campaign_id
                     where ci.instance_id = i.id and c.status = 'ACTIVE')""";

    private final NamedParameterJdbcTemplate jdbc;
    private final PublishingProperties props;

    public CapacityService(NamedParameterJdbcTemplate jdbc, PublishingProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    public enum Level {
        /** Nenhum número apto a publicar. */
        NO_NUMBERS,
        /** Faltam números para o movimento atual. */
        SHORT,
        /** Dá conta, mas não se um número cair. */
        NO_RESERVE,
        OK
    }

    /** {@code groupsNotAdmin}: grupos ativos em que é participante comum. {@code ready}: conectado, em campanha ativa e com permissão em algum grupo ativo. */
    public record NumberUsage(UUID id, String name, InstanceStatus status, long sentToday, long sentThisHour,
                              long groups, long groupsNotAdmin, boolean inCampaign, boolean ready) {
    }

    /** {@code onlyNumber} nulo: nenhum número apto publica no grupo. */
    public record GroupRisk(UUID id, String name, String onlyNumber) {
    }

    /**
     * @param peakPerDay  mensagens no dia mais cheio do período
     * @param needed      números para esse movimento, usando até 80% do limite
     * @param recommended {@code needed} + 1 de reserva
     * @param groupsFit   quantos grupos os números aptos atendem no ritmo atual, mantendo 1 de reserva (nulo = sem envios no período)
     */
    public record Capacity(Level level, int maxPerHour, int maxPerDay, long peakPerDay, double offersPerGroup,
                           int ready, int needed, int recommended, long activeGroups, Long groupsFit,
                           List<NumberUsage> numbers, long groupsWithoutNumber, long groupsWithoutReserve,
                           List<GroupRisk> groupsAtRisk) {
    }

    private record Peak(long sent, long groups) {
    }

    private record GroupRow(UUID id, String name, long numbers, String onlyNumber) {
    }

    @Transactional(readOnly = true)
    public Capacity capacity(UUID tenantId) {
        ZonedDateTime now = Instant.now().atZone(props.zone());
        ZonedDateTime today = now.toLocalDate().atStartOfDay(props.zone());
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenant", tenantId)
                .addValue("zone", props.zone().getId())
                .addValue("hour", offset(now.truncatedTo(ChronoUnit.HOURS)))
                .addValue("today", offset(today))
                .addValue("since", offset(today.minusDays(DAYS - 1)));

        List<NumberUsage> numbers = numbers(params);
        List<GroupRow> groups = groups(params);
        Peak peak = jdbc.query("""
                select count(*) as sent, count(distinct coalesce(p.group_id::text, p.group_name)) as groups
                  from publications p
                 where p.tenant_id = :tenant and p.status = 'SENT' and p.sent_at >= :since
                 group by (p.sent_at at time zone :zone)::date
                 order by sent desc, groups desc limit 1""", params,
                (rs, n) -> new Peak(rs.getLong("sent"), rs.getLong("groups"))).stream().findFirst().orElse(new Peak(0, 0));

        int ready = (int) numbers.stream().filter(NumberUsage::ready).count();
        double perNumber = props.maxPerDay() * TARGET;
        int needed = Math.max(1, (int) Math.ceil(peak.sent() / perNumber));
        double offersPerGroup = peak.groups() == 0 ? 0 : (double) peak.sent() / peak.groups();
        Long groupsFit = peak.sent() == 0 ? null : (long) Math.floor(Math.max(ready - 1, 0) * perNumber / offersPerGroup);
        List<GroupRow> risky = groups.stream().filter(g -> g.numbers() < 2).toList();
        long without = risky.stream().filter(g -> g.numbers() == 0).count();
        return new Capacity(level(ready, needed), props.maxPerHour(), props.maxPerDay(), peak.sent(), offersPerGroup,
                ready, needed, needed + 1, groups.size(), groupsFit, numbers, without, risky.size() - without,
                risky.stream().limit(MAX_GROUPS).map(g -> new GroupRisk(g.id(), g.name(), g.onlyNumber())).toList());
    }

    static Level level(int ready, int needed) {
        if (ready == 0) {
            return Level.NO_NUMBERS;
        }
        return ready < needed ? Level.SHORT : ready == needed ? Level.NO_RESERVE : Level.OK;
    }

    private List<NumberUsage> numbers(MapSqlParameterSource params) {
        return jdbc.query("""
                select i.id, i.display_name, i.status,
                       (select count(*) from publications p where p.tenant_id = :tenant and p.instance_id = i.id
                           and p.status = 'SENT' and p.sent_at >= :today) as today,
                       (select count(*) from publications p where p.tenant_id = :tenant and p.instance_id = i.id
                           and p.status = 'SENT' and p.sent_at >= :hour) as hour,
                       (select count(*) from group_senders s join whatsapp_groups g on g.id = s.group_id
                         where s.instance_id = i.id and\s""" + RECEIVES + " and " + CAN_SEND + """
                       ) as groups,
                       (select count(*) from group_senders s join whatsapp_groups g on g.id = s.group_id
                         where s.instance_id = i.id and s.status = 'ACTIVE' and s.role = 'MEMBER' and\s""" + RECEIVES
                + ") as not_admin, "
                + IN_CAMPAIGN + " as in_campaign from whatsapp_instances i where i.tenant_id = :tenant order by i.created_at",
                params, (rs, n) -> {
                    InstanceStatus status = InstanceStatus.valueOf(rs.getString("status"));
                    long groups = rs.getLong("groups");
                    boolean inCampaign = rs.getBoolean("in_campaign");
                    return new NumberUsage(rs.getObject("id", UUID.class), rs.getString("display_name"), status,
                            rs.getLong("today"), rs.getLong("hour"), groups, rs.getLong("not_admin"), inCampaign,
                            status == InstanceStatus.CONNECTED && inCampaign && groups > 0);
                });
    }

    /** Grupos que recebem campanhas, com quantos números aptos publicam em cada um; os mais frágeis primeiro. */
    private List<GroupRow> groups(MapSqlParameterSource params) {
        return jdbc.query("""
                select g.id, g.name, count(i.id) as numbers, min(i.display_name) as only_number
                  from whatsapp_groups g
                  left join group_senders s on s.group_id = g.id and\s""" + CAN_SEND + """

                  left join whatsapp_instances i on i.id = s.instance_id and i.status = 'CONNECTED' and\s""" + IN_CAMPAIGN
                + " where g.tenant_id = :tenant and " + RECEIVES + " group by g.id, g.name order by numbers, lower(g.name)",
                params, (rs, n) -> new GroupRow(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getLong("numbers"), rs.getString("only_number")));
    }

    private static OffsetDateTime offset(ZonedDateTime at) {
        return at.toOffsetDateTime();
    }
}
