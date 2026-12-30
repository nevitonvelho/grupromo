package com.grupix.report;

import com.grupix.campaign.PublishingProperties;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Evolução dos participantes dos grupos ativos da empresa, por dia. Só há histórico desde que o registro diário começou
 * (ou desde que o grupo foi ativado). Em dias sem leitura vale a contagem anterior.
 */
@Service
public class GroupGrowthService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;

    public GroupGrowthService(NamedParameterJdbcTemplate jdbc, PublishingProperties props) {
        this.jdbc = jdbc;
        this.zone = props.zone();
    }

    /** {@code members} nulo: ainda sem registro. {@code change} nulo: sem dia anterior para comparar. */
    public record MemberDay(LocalDate date, Integer members, Integer change) {
    }

    /** {@code change}: saldo do período (entradas menos saídas); nulo com um único dia de registro. */
    public record GroupGrowth(UUID id, String name, Integer members, Integer change, long sent, List<MemberDay> days) {
    }

    /**
     * {@code days} soma os grupos; a variação soma a de cada grupo, para um grupo novo na lista não parecer crescimento.
     * {@code since}: primeiro dia registrado.
     */
    public record GrowthReport(LocalDate since, List<MemberDay> days, List<GroupGrowth> groups) {
    }

    @Transactional(readOnly = true)
    public GrowthReport growth(UUID tenantId, LocalDate from, LocalDate requestedTo) {
        ReportService.length(from, requestedTo);
        LocalDate today = LocalDate.now(zone);
        LocalDate to = requestedTo.isAfter(today) ? today : requestedTo;
        List<LocalDate> dates = from.isAfter(to) ? List.of() : from.datesUntil(to.plusDays(1)).toList();
        MapSqlParameterSource params = new MapSqlParameterSource("tenant", tenantId).addValue("from", from)
                .addValue("to", to).addValue("start", from.atStartOfDay(zone).toOffsetDateTime())
                .addValue("end", to.plusDays(1).atStartOfDay(zone).toOffsetDateTime());

        Map<UUID, TreeMap<LocalDate, Integer>> counts = new HashMap<>();
        // Os dias do período e, antes dele, só o último registro de cada grupo (o ponto de partida).
        jdbc.query("""
                select d.group_id, d.day, d.members from group_member_days d
                  join whatsapp_groups g on g.id = d.group_id
                 where g.tenant_id = :tenant and g.active and d.day <= :to
                   and d.day >= coalesce((select max(b.day) from group_member_days b
                                           where b.group_id = d.group_id and b.day < :from), :from)""", params,
                rs -> {
                    counts.computeIfAbsent(rs.getObject("group_id", UUID.class), k -> new TreeMap<>())
                            .put(rs.getObject("day", LocalDate.class), rs.getInt("members"));
                });

        // Grupos preparados (vazios, à espera no link de convite) ainda não contam.
        List<GroupGrowth> groups = jdbc.query("""
                select g.id, g.name, g.participants_count,
                       (select count(*) from publications p where p.group_id = g.id and p.tenant_id = :tenant
                           and p.status = 'SENT' and p.sent_at >= :start and p.sent_at < :end) as sent
                  from whatsapp_groups g
                 where g.tenant_id = :tenant and g.active and g.link_state is distinct from 'PREPARED'""", params,
                (rs, n) -> group(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getObject("participants_count", Integer.class), rs.getLong("sent"), dates,
                        counts.getOrDefault(rs.getObject("id", UUID.class), new TreeMap<>())));
        groups.sort(Comparator.comparing(GroupGrowth::members, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(GroupGrowth::name));

        LocalDate since = jdbc.queryForObject("""
                select min(d.day) from group_member_days d join whatsapp_groups g on g.id = d.group_id
                 where g.tenant_id = :tenant and g.active""", params, LocalDate.class);
        return new GrowthReport(since, total(dates, groups), groups);
    }

    private static GroupGrowth group(UUID id, String name, Integer now, long sent, List<LocalDate> dates,
                                     TreeMap<LocalDate, Integer> counts) {
        List<MemberDay> days = new ArrayList<>(dates.size());
        Integer change = null;
        Integer last = now;
        for (LocalDate date : dates) {
            Map.Entry<LocalDate, Integer> current = counts.floorEntry(date);
            Map.Entry<LocalDate, Integer> before = counts.lowerEntry(date);
            Integer diff = current == null || before == null ? null : current.getValue() - before.getValue();
            days.add(new MemberDay(date, current == null ? null : current.getValue(), diff));
            if (diff != null) {
                change = (change == null ? 0 : change) + diff;
            }
            last = current == null ? last : current.getValue();
        }
        return new GroupGrowth(id, name, last, change, sent, days);
    }

    private static List<MemberDay> total(List<LocalDate> dates, List<GroupGrowth> groups) {
        List<MemberDay> days = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++) {
            Integer members = null;
            Integer change = null;
            for (GroupGrowth g : groups) {
                MemberDay d = g.days().get(i);
                members = d.members() == null ? members : Integer.valueOf((members == null ? 0 : members) + d.members());
                change = d.change() == null ? change : Integer.valueOf((change == null ? 0 : change) + d.change());
            }
            days.add(new MemberDay(dates.get(i), members, change));
        }
        return days;
    }
}
