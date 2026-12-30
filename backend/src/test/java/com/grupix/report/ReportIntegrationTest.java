package com.grupix.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class ReportIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    Account account;
    UUID campaign;
    int seq;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Relatorios");
        campaign = campaign("Natal");
    }

    @Test
    void aggregatesByDayHourAndDimensionInBrasiliaTime() throws Exception {
        // 23:30 de 10/12 em Brasília (já é dia 11 em UTC)
        publication(campaign, "Fone", "Grupo A", "Vendas", "SENT", "2026-12-10T23:30-03:00", null);
        publication(campaign, "Fone", "Grupo B", "Vendas", "SENT", "2026-12-12T09:10-03:00", null);
        publication(campaign, "Mouse", "Grupo A", "Vendas", "FAILED", "2026-12-12T09:20-03:00", "Recusada");
        publication(campaign, "Mouse", "Grupo B", null, "CANCELLED", "2026-12-12T09:30-03:00", "Repetida");
        // Período anterior e fora dos dois períodos
        publication(campaign, "Fone", "Grupo A", "Vendas", "SENT", "2026-12-09T10:00-03:00", null);
        publication(campaign, "Fone", "Grupo A", "Vendas", "SENT", "2026-12-13T00:00-03:00", null);

        JsonNode r = report(account, "from=2026-12-10&to=2026-12-12");
        assertThat(r.at("/totals/sent").asInt()).isEqualTo(2);
        assertThat(r.at("/totals/failed").asInt()).isEqualTo(1);
        assertThat(r.at("/totals/cancelled").asInt()).isEqualTo(1);
        assertThat(r.at("/totals/groupsReached").asInt()).isEqualTo(2);
        assertThat(r.at("/previous/sent").asInt()).isEqualTo(1);
        assertThat(r.get("days").findValuesAsText("date")).containsExactly("2026-12-10", "2026-12-11", "2026-12-12");
        assertThat(r.get("days").findValuesAsText("sent")).containsExactly("1", "0", "1");
        assertThat(r.get("hours")).hasSize(24);
        assertThat(r.at("/hours/23/sent").asInt()).isEqualTo(1);
        assertThat(r.at("/hours/9/sent").asInt()).isEqualTo(1);
        assertThat(r.get("groups").findValuesAsText("name")).containsExactly("Grupo A", "Grupo B");
        assertThat(r.get("offers").findValuesAsText("name")).containsExactly("Fone", "Mouse");
        assertThat(r.get("instances")).hasSize(1);
        assertThat(r.get("reasons").findValuesAsText("message")).containsExactly("Recusada", "Repetida");
    }

    @Test
    void groupGrowthRecordsEachDayAndCountsOnlyActiveGroups() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
        UUID growing = group("Crescendo", true, 100);
        UUID recent = group("Novo", true, 50);
        group("De terceiros", false, 900);
        jdbc.update("insert into group_member_days values (?, ?, 90), (?, ?, 95)", growing, today.minusDays(9), growing, today.minusDays(2));
        // Várias leituras no dia: vale a última.
        jdbc.update("update whatsapp_groups set participants_count = 103 where id = ?", growing);
        jdbc.update("update whatsapp_groups set participants_count = 102 where id = ?", growing);

        JsonNode r = json.readTree(mvc.perform(get("/api/v1/reports/groups?from=" + today.minusDays(3) + "&to=" + today.plusDays(5))
                .header(HttpHeaders.AUTHORIZATION, account.bearer())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.get("since").asText()).isEqualTo(today.minusDays(9).toString());
        assertThat(r.get("groups").findValuesAsText("name")).containsExactly("Crescendo", "Novo");
        JsonNode g = r.at("/groups/0");
        assertThat(g.get("days").findValuesAsText("members")).containsExactly("90", "95", "95", "102"); // sem dias futuros
        assertThat(g.get("change").asInt()).isEqualTo(12);
        assertThat(r.at("/groups/1/id").asText()).isEqualTo(recent.toString());
        assertThat(r.at("/groups/1").hasNonNull("change")).isFalse();
        // O grupo novo entra na soma, mas não como crescimento.
        assertThat(r.at("/days/3/members").asInt()).isEqualTo(152);
        assertThat(r.at("/days/3/change").asInt()).isEqualTo(7);

        Account other = TestApi.register(mvc, json, "Outra");
        mvc.perform(get("/api/v1/reports/groups?from=" + today + "&to=" + today).header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.groups").isEmpty());
    }

    private UUID group(String name, boolean active, int members) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into whatsapp_groups (id, tenant_id, jid, name, participants_count, active) values (?, ?, ?, ?, ?, ?)",
                id, account.tenantId(), id + "@g.us", name, members, active);
        return id;
    }

    @Test
    void filtersByCampaignIsolatesTenantsAndValidatesPeriod() throws Exception {
        UUID other = campaign("Verão");
        publication(campaign, "Fone", "Grupo A", "Vendas", "SENT", "2026-12-10T10:00-03:00", null);
        publication(other, "Fone", "Grupo A", "Vendas", "SENT", "2026-12-10T11:00-03:00", null);
        String period = "from=2026-12-10&to=2026-12-10";

        assertThat(report(account, period).get("campaigns")).hasSize(2);
        JsonNode filtered = report(account, period + "&campaignId=" + other);
        assertThat(filtered.get("campaigns").findValuesAsText("name")).containsExactly("Verão");
        assertThat(filtered.at("/totals/sent").asInt()).isEqualTo(1);

        Account stranger = TestApi.register(mvc, json, "Outra");
        JsonNode empty = report(stranger, period + "&campaignId=" + other);
        assertThat(empty.at("/totals/sent").asInt()).isZero();
        assertThat(empty.get("campaigns")).isEmpty();

        for (String invalid : new String[] {"from=2026-12-10&to=2026-12-09", "from=2025-01-01&to=2026-12-09"}) {
            mvc.perform(get("/api/v1/reports/publications?" + invalid).header(HttpHeaders.AUTHORIZATION, account.bearer()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("invalid-period"));
        }
        mvc.perform(get("/api/v1/reports/publications?" + period)).andExpect(status().isUnauthorized());
    }

    private JsonNode report(Account a, String query) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/reports/publications?" + query)
                        .header(HttpHeaders.AUTHORIZATION, a.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private UUID tenantId() throws Exception {
        return UUID.fromString(json.readTree(mvc.perform(get("/api/v1/me")
                .header(HttpHeaders.AUTHORIZATION, account.bearer())).andReturn().getResponse().getContentAsString())
                .at("/tenant/id").asText());
    }

    private UUID campaign(String name) throws Exception {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into campaigns (id, tenant_id, name, status, message_body, schedule_type, start_at, interval_seconds)
                values (?, ?, ?, 'COMPLETED', 'x', 'NOW', now(), 60)""", id, tenantId(), name);
        return id;
    }

    private void publication(UUID campaignId, String offer, String group, String instance, String status, String at,
                             String error) throws Exception {
        jdbc.update("""
                insert into publications (id, tenant_id, campaign_id, run_number, seq, offer_title, group_name,
                                          instance_name, status, due_at, sent_at, error_message)
                values (?, ?, ?, 1, ?, ?, ?, ?, ?, ?::timestamptz, case when ? = 'SENT' then ?::timestamptz end, ?)""",
                UUID.randomUUID(), tenantId(), campaignId, seq++, offer, group, instance, status, at, status, at, error);
    }
}
