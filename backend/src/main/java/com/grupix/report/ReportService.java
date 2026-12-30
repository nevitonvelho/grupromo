package com.grupix.report;

import com.grupix.campaign.PublishingProperties;
import com.grupix.shared.error.BusinessException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Relatório de publicações, agregado no banco. A data de uma publicação é a do envio; nas que não
 * saíram, é o horário em que deveriam sair. Dias e horas no fuso das publicações (Brasília).
 */
@Service
public class ReportService {

    static final int MAX_DAYS = 366;
    private static final int MAX_ROWS = 100;

    private static final String AT = "coalesce(p.sent_at, p.due_at)";
    private static final String COUNTS = """
            count(*) filter (where p.status = 'SENT') as sent,
            count(*) filter (where p.status = 'FAILED') as failed,
            count(*) filter (where p.status = 'CANCELLED') as cancelled""";

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zone;

    public ReportService(NamedParameterJdbcTemplate jdbc, PublishingProperties props) {
        this.jdbc = jdbc;
        this.zone = props.zone();
    }

    /** {@code from} e {@code to} inclusivos. */
    public record Filter(LocalDate from, LocalDate to, UUID campaignId, UUID instanceId, UUID groupId) {
    }

    public record Totals(long sent, long failed, long cancelled, long pending, long groupsReached) {
    }

    public record Day(LocalDate date, long sent, long failed, long cancelled) {
    }

    public record Hour(int hour, long sent) {
    }

    /** {@code id} nulo: o item foi excluído; o nome vem do histórico. */
    public record Row(UUID id, String name, long sent, long failed, long cancelled) {
    }

    public record Reason(String status, String message, long count) {
    }

    /** {@code previous}: mesmo número de dias imediatamente antes do período. */
    public record PublicationReport(Totals totals, Totals previous, List<Day> days, List<Hour> hours,
                                    List<Row> campaigns, List<Row> groups, List<Row> instances, List<Row> offers,
                                    List<Reason> reasons) {
    }

    @Transactional(readOnly = true)
    public PublicationReport publications(UUID tenantId, Filter f) {
        long length = length(f.from(), f.to());
        String where = where(f);
        MapSqlParameterSource params = params(tenantId, f, f.from(), f.to());
        return new PublicationReport(
                totals(where, params),
                totals(where, params(tenantId, f, f.from().minusDays(length), f.from().minusDays(1))),
                days(where, params, f.from(), length),
                hours(where, params),
                rows(where, params, "p.campaign_id", "c.name", "join campaigns c on c.id = p.campaign_id", ""),
                rows(where, params, "p.group_id", "coalesce(g.name, p.group_name)",
                        "left join whatsapp_groups g on g.id = p.group_id", ""),
                // Canceladas antes do envio não têm número.
                rows(where, params, "p.instance_id", "coalesce(i.display_name, p.instance_name)",
                        "left join whatsapp_instances i on i.id = p.instance_id", " and p.instance_name is not null"),
                rows(where, params, "p.offer_id", "coalesce(o.title, p.offer_title)",
                        "left join offers o on o.id = p.offer_id", ""),
                jdbc.query("""
                        select p.status, coalesce(p.error_message, 'Motivo não informado') as message, count(*) as total
                          from publications p""" + where + """
                         and p.status in ('FAILED', 'CANCELLED')
                         group by 1, 2 order by total desc, message limit 10""", params,
                        (rs, n) -> new Reason(rs.getString("status"), rs.getString("message"), rs.getLong("total"))));
    }

    /** Dias do período, inclusivos. */
    static long length(LocalDate from, LocalDate to) {
        long length = ChronoUnit.DAYS.between(from, to) + 1;
        if (length < 1) {
            throw invalid("A data final precisa ser igual ou posterior à inicial.");
        }
        if (length > MAX_DAYS) {
            throw invalid("Escolha um período de até 1 ano.");
        }
        return length;
    }

    private Totals totals(String where, MapSqlParameterSource params) {
        return jdbc.queryForObject("select " + COUNTS + """
                , count(*) filter (where p.status in ('PENDING', 'PROCESSING')) as pending,
                  count(distinct coalesce(p.group_id::text, p.group_name)) filter (where p.status = 'SENT') as reached
                  from publications p""" + where, params,
                (rs, n) -> new Totals(rs.getLong("sent"), rs.getLong("failed"), rs.getLong("cancelled"),
                        rs.getLong("pending"), rs.getLong("reached")));
    }

    /** Todos os dias do período, inclusive os sem publicações. */
    private List<Day> days(String where, MapSqlParameterSource params, LocalDate from, long length) {
        Map<LocalDate, Day> found = new HashMap<>();
        jdbc.query("select (" + AT + " at time zone :zone)::date as day, " + COUNTS + " from publications p" + where
                + " group by 1", params, (rs, n) -> new Day(rs.getObject("day", LocalDate.class), rs.getLong("sent"),
                rs.getLong("failed"), rs.getLong("cancelled"))).forEach(d -> found.put(d.date(), d));
        return from.datesUntil(from.plusDays(length)).map(d -> found.getOrDefault(d, new Day(d, 0, 0, 0))).toList();
    }

    private List<Hour> hours(String where, MapSqlParameterSource params) {
        Map<Integer, Long> found = new HashMap<>();
        jdbc.query("select extract(hour from " + AT + " at time zone :zone)::int as hour, count(*) as sent"
                + " from publications p" + where + " and p.status = 'SENT' group by 1", params,
                (rs, n) -> new Hour(rs.getInt("hour"), rs.getLong("sent"))).forEach(h -> found.put(h.hour(), h.sent()));
        return IntStream.range(0, 24).mapToObj(h -> new Hour(h, found.getOrDefault(h, 0L))).toList();
    }

    private List<Row> rows(String where, MapSqlParameterSource params, String id, String name, String join, String extra) {
        RowMapper<Row> mapper = (rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getLong("sent"), rs.getLong("failed"), rs.getLong("cancelled"));
        return jdbc.query("select " + id + " as id, " + name + " as name, " + COUNTS + " from publications p " + join
                + where + " and p.status in ('SENT', 'FAILED', 'CANCELLED')" + extra
                + " group by 1, 2 order by sent desc, failed desc, cancelled desc, name limit " + MAX_ROWS, params, mapper);
    }

    /** Só fragmentos fixos; os valores vão sempre por parâmetro. */
    private static String where(Filter f) {
        return " where p.tenant_id = :tenant and " + AT + " >= :start and " + AT + " < :end"
                + (f.campaignId() == null ? "" : " and p.campaign_id = :campaign")
                + (f.instanceId() == null ? "" : " and p.instance_id = :instance")
                + (f.groupId() == null ? "" : " and p.group_id = :group") + " ";
    }

    private MapSqlParameterSource params(UUID tenantId, Filter f, LocalDate from, LocalDate to) {
        return new MapSqlParameterSource()
                .addValue("tenant", tenantId)
                .addValue("zone", zone.getId())
                .addValue("start", startOf(from))
                .addValue("end", startOf(to.plusDays(1)))
                .addValue("campaign", f.campaignId())
                .addValue("instance", f.instanceId())
                .addValue("group", f.groupId());
    }

    private OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(zone).toOffsetDateTime();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-period", message);
    }
}
