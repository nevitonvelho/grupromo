package com.grupix.campaign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.campaign.worker.CampaignPlanner;
import com.grupix.campaign.worker.PublicationEnqueuer;
import com.grupix.campaign.worker.PublicationProcessor;
import com.grupix.campaign.worker.PublicationQueue;
import com.grupix.campaign.worker.PublicationReaper;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.integration.evolution.EvolutionModels.GroupMembers;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
import com.grupix.store.ShopeeAffiliateClient;
import com.grupix.store.StoreException;
import com.grupix.store.StoreProduct;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Campanhas de ponta a ponta com o worker executado passo a passo (planejador → enfileirador →
 * processador) e a Evolution API simulada.
 */
@IntegrationTest
class CampaignIntegrationTest {

    static final String PHONE_A = "5511911110000";
    static final String PHONE_B = "5511922220000";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EvolutionApiClient evolution;
    @Autowired ShopeeAffiliateClient shopee;
    @Autowired com.grupix.store.MercadoLivreClient meli;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CampaignPlanner planner;
    @Autowired com.grupix.campaign.worker.AdminPromoter promoter;
    @Autowired com.grupix.campaign.worker.CampaignGroupKeeper keeper;
    @Autowired com.grupix.campaign.worker.CloneCollector collector;
    @Autowired com.grupix.campaign.worker.CloneListeners listeners;
    @Autowired PublicationEnqueuer enqueuer;
    @Autowired PublicationProcessor processor;
    @Autowired PublicationReaper reaper;
    @Autowired PublicationQueue queue;

    Account account;
    String instanceA;
    String instanceB;
    Map<String, String> groupIds = new HashMap<>();
    String offerId;

    @BeforeEach
    void setUp() throws Exception {
        // O banco é compartilhado entre os testes: encerra o que ficou em aberto de testes anteriores.
        jdbc.update("update publications set status = 'CANCELLED' where status in ('PENDING', 'PROCESSING')");
        jdbc.update("update campaigns set status = 'CANCELLED', next_run_at = null where status in ('ACTIVE', 'PAUSED')");
        reset(evolution);
        when(evolution.webhookUrl(anyString())).thenAnswer(i -> "http://backend:8080/webhooks/evolution/" + i.getArgument(0));
        account = TestApi.register(mvc, json, "Campanhas");
        instanceA = createInstance("Vendas A");
        instanceB = createInstance("Vendas B");
        markConnected(instanceA, PHONE_A);
        markConnected(instanceB, PHONE_B);
        // Grupo 1: os dois números participam. Grupo 2: só o número A. Grupo 3: só admins (A é admin).
        when(evolution.fetchGroups(evolutionName(instanceA))).thenReturn(List.of(
                new GroupInfo("1@g.us", "Grupo Um", 50, false, Map.of()),
                new GroupInfo("2@g.us", "Grupo Dois", 50, false, Map.of()),
                new GroupInfo("3@g.us", "Grupo Admins", 50, true, Map.of(PHONE_A, GroupRole.ADMIN))));
        when(evolution.fetchGroups(evolutionName(instanceB))).thenReturn(List.of(
                new GroupInfo("1@g.us", "Grupo Um", 50, false, Map.of())));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        JsonNode page = read(mvc.perform(auth(get("/api/v1/groups?size=100"))));
        for (JsonNode g : page.get("items")) {
            groupIds.put(g.get("name").asText(), g.get("id").asText());
        }
        activate("Grupo Um", "Grupo Dois", "Grupo Admins");
        offerId = createOffer("Fone Bluetooth", "199.90", "99.90");
        when(evolution.sendText(anyString(), anyString(), anyString())).thenReturn("WA-MSG-1");
        clearThrottle();
    }

    @Test
    void campaignPublishesEachOfferInEachGroupWithRenderedTextAndRespectsPacing() throws Exception {
        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um"), groupIds.get("Grupo Dois")),
                List.of(instanceA)), 201).get("summary").get("id").asText();

        List<UUID> queued = runUntilQueued();
        assertThat(queued).hasSize(2);
        processor.process(queued.get(0));
        processor.process(queued.get(1));

        // Um só número: a segunda mensagem espera o intervalo mínimo (não é enviada de imediato).
        verify(evolution, times(1)).sendText(eq(evolutionName(instanceA)), anyString(), anyString());
        verify(evolution).sendText(eq(evolutionName(instanceA)), eq("2@g.us"),
                org.mockito.ArgumentMatchers.contains("*R$ 99,90*"));
        JsonNode pubs = publications("campaignId=" + id);
        assertThat(statuses(pubs)).containsExactlyInAnyOrder("SENT", "PENDING");
        JsonNode pending = find(pubs, "PENDING");
        assertThat(Instant.parse(pending.get("dueAt").asText())).isAfter(Instant.now().plusSeconds(40));

        // Liberado o intervalo, a segunda sai e a campanha (única) é concluída.
        clearThrottle();
        jdbc.update("update publications set due_at = now() where status = 'PENDING' and campaign_id = ?::uuid", id);
        enqueuer.tick(Instant.now()).forEach(processor::process);
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("SENT");
        JsonNode detail = read(mvc.perform(auth(get("/api/v1/campaigns/" + id))));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("COMPLETED");
        assertThat(detail.at("/summary/stats/sent").asInt()).isEqualTo(2);
        assertThat(detail.at("/summary/editable").asBoolean()).isFalse();
        JsonNode sent = publications("campaignId=" + id).get("items").get(0);
        assertThat(sent.get("instanceName").asText()).isEqualTo("Vendas A");
        assertThat(sent.get("campaignName").asText()).isEqualTo("Campanha teste");

        // A mesma oferta no mesmo grupo dentro de 12 h não é repetida (outra campanha).
        clearThrottle();
        String again = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201)
                .get("summary").get("id").asText();
        runUntilQueued().forEach(processor::process);
        JsonNode repeated = publications("campaignId=" + again).get("items").get(0);
        assertThat(repeated.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(repeated.get("errorMessage").asText()).contains("12 h");
        verify(evolution, times(2)).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void validatesGroupsNumbersOffersMessageAndSchedule() throws Exception {
        String um = groupIds.get("Grupo Um");
        // Grupo desativado
        mvc.perform(auth(patch("/api/v1/groups/" + groupIds.get("Grupo Dois"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}")).andExpect(status().isOk());
        expectError(body(List.of(offerId), List.of(groupIds.get("Grupo Dois")), List.of(instanceA)), "group-inactive");
        // Grupo só de admins em que B não é admin; B também não participa do Grupo Admins
        expectError(body(List.of(offerId), List.of(groupIds.get("Grupo Admins")), List.of(instanceB)),
                "group-without-sender");
        // Variável desconhecida
        Map<String, Object> b = body(List.of(offerId), List.of(um), List.of(instanceA));
        b.put("messageBody", "Oferta {produto}");
        expectError(b, "unknown-variable");
        // Intervalo menor que o mínimo
        b = body(List.of(offerId), List.of(um), List.of(instanceA));
        b.put("intervalSeconds", 10);
        expectError(b, "interval-too-short");
        // Data no passado
        b = body(List.of(offerId), List.of(um), List.of(instanceA));
        b.put("scheduleType", "ONCE");
        b.put("startAt", Instant.now().minusSeconds(3600).toString());
        expectError(b, "invalid-schedule");
        // Recorrência mínima de 30 min
        b = body(List.of(offerId), List.of(um), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 10);
        mvc.perform(auth(post("/api/v1/campaigns")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(b))).andExpect(status().isBadRequest());
        // Oferta inativa
        mvc.perform(auth(put("/api/v1/offers/" + offerId)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer("Fone Bluetooth", "199.90", "99.90", "INACTIVE"))))
            .andExpect(status().isOk());
        expectError(body(List.of(offerId), List.of(um), List.of(instanceA)), "offer-inactive");

        // Outra empresa não vê nem usa nada desta
        Account other = TestApi.register(mvc, json, "Outra");
        mvc.perform(post("/api/v1/campaigns").header(HttpHeaders.AUTHORIZATION, other.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body(List.of(offerId), List.of(um), List.of(instanceA)))))
            .andExpect(status().isNotFound());
    }

    @Test
    void scheduledCampaignCanBeEditedPausedResumedAndCancelled() throws Exception {
        Map<String, Object> b = body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "ONCE");
        b.put("startAt", Instant.now().plusSeconds(3600).toString());
        String id = createCampaign(b, 201).get("summary").get("id").asText();

        // Ainda não venceu: nada é planejado
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isZero();
        JsonNode scheduled = read(mvc.perform(auth(get("/api/v1/campaigns?view=SCHEDULED"))));
        assertThat(scheduled.get("items").get(0).get("id").asText()).isEqualTo(id);

        b.put("name", "Campanha editada");
        mvc.perform(auth(put("/api/v1/campaigns/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(b)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.name").value("Campanha editada"));

        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/pause"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.status").value("PAUSED"));
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/pause"))).andExpect(status().isConflict());
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/resume"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.status").value("ACTIVE"));

        // Executa (vencida) e cancela antes do envio: as pendentes são canceladas
        jdbc.update("update campaigns set next_run_at = now() - interval '1 second' where id = ?::uuid", id);
        planner.tick(Instant.now());
        mvc.perform(auth(put("/api/v1/campaigns/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(b)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("campaign-not-editable"));
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/cancel"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.status").value("CANCELLED"));
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("CANCELLED");
        assertThat(enqueuer.tick(Instant.now())).isEmpty();
        verify(evolution, never()).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void transientFailureRetriesWithAlternativeNumberAndRejectionFails() throws Exception {
        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")),
                List.of(instanceA, instanceB)), 201).get("summary").get("id").asText();
        when(evolution.sendText(eq(evolutionName(instanceA)), anyString(), anyString()))
                .thenThrow(new EvolutionException(503, "indisponível"));

        runUntilQueued().forEach(processor::process);
        JsonNode p = publications("campaignId=" + id).get("items").get(0);
        assertThat(p.get("status").asText()).isEqualTo("PENDING");
        assertThat(p.get("attempts").asInt()).isEqualTo(1);
        assertThat(p.get("errorMessage").asText()).contains("Nova tentativa");

        // Na nova tentativa, usa o número B (o A falhou)
        jdbc.update("update publications set due_at = now() where campaign_id = ?::uuid", id);
        enqueuer.tick(Instant.now()).forEach(processor::process);
        p = publications("campaignId=" + id).get("items").get(0);
        assertThat(p.get("status").asText()).isEqualTo("SENT");
        assertThat(p.get("instanceName").asText()).isEqualTo("Vendas B");
        assertThat(p.get("attempts").asInt()).isEqualTo(2);

        // Recusa definitiva (4xx): falha sem nova tentativa
        clearThrottle();
        when(evolution.sendText(eq(evolutionName(instanceA)), anyString(), anyString()))
                .thenThrow(new EvolutionException(400, "não participa do grupo"));
        String offer2 = createOffer("Mouse", null, "49.90");
        String id2 = createCampaign(body(List.of(offer2), List.of(groupIds.get("Grupo Dois")), List.of(instanceA)), 201)
                .get("summary").get("id").asText();
        runUntilQueued().forEach(processor::process);
        p = publications("campaignId=" + id2).get("items").get(0);
        assertThat(p.get("status").asText()).isEqualTo("FAILED");
        assertThat(p.get("errorMessage").asText()).contains("recusou");
        assertThat(read(mvc.perform(auth(get("/api/v1/campaigns/" + id2)))).at("/summary/status").asText())
                .isEqualTo("COMPLETED");
    }

    @Test
    void memberNumberInCampaignBecomesAdminAndOnlyThenPublishes() throws Exception {
        // O B entra no grupo só de admins como participante comum.
        when(evolution.fetchGroups(evolutionName(instanceB))).thenReturn(List.of(
                new GroupInfo("3@g.us", "Grupo Admins", 50, true, Map.of(PHONE_A, GroupRole.ADMIN))));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        promoter.tick(Instant.now());
        verify(evolution, never()).promoteToAdmin(anyString(), anyString(), anyString()); // sem campanha, não mexe

        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Admins")), List.of(instanceB)), 201)
                .at("/summary/id").asText();
        runUntilQueued().forEach(processor::process);
        assertThat(statuses(publications("campaignId=" + id))).containsExactly("PENDING"); // espera a promoção

        // Pausada também promove: o número fica pronto para quando ela voltar.
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/pause"))).andExpect(status().isOk());
        Instant now = Instant.now();
        org.mockito.Mockito.doThrow(new EvolutionException(503, "x")).doNothing()
                .when(evolution).promoteToAdmin(anyString(), anyString(), anyString());
        promoter.tick(now);
        promoter.tick(now.plusSeconds(20)); // falhou: só tenta de novo depois de 1 min
        verify(evolution, times(1)).promoteToAdmin(evolutionName(instanceA), "3@g.us", PHONE_B);
        promoter.tick(now.plusSeconds(61));
        promoter.tick(now.plusSeconds(600)); // já é admin
        verify(evolution, times(2)).promoteToAdmin(evolutionName(instanceA), "3@g.us", PHONE_B);
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/resume"))).andExpect(status().isOk());

        jdbc.update("update publications set due_at = now() where campaign_id = ?::uuid", id);
        enqueuer.tick(Instant.now()).forEach(processor::process);
        JsonNode p = publications("campaignId=" + id).at("/items/0");
        assertThat(p.get("status").asText()).isEqualTo("SENT");
        assertThat(p.get("instanceName").asText()).isEqualTo("Vendas B");
    }

    @Test
    void campaignNumberOutsideTheGroupIsAddedPromotedAndKeptAdmin() throws Exception {
        Instant now = Instant.now();
        keeper.tick(now);
        verify(evolution, never()).groupMembers(anyString(), anyString()); // sem campanha, não mexe

        // O B não participa do Grupo Admins; o A administra.
        var onlyA = new GroupMembers(Map.of(PHONE_A, GroupRole.ADMIN), true, 50);
        when(evolution.groupMembers(evolutionName(instanceA), "3@g.us")).thenReturn(
                new GroupMembers(Map.of(PHONE_A, GroupRole.ADMIN), false, 50), onlyA);
        when(evolution.addParticipant(anyString(), anyString(), anyString())).thenReturn(200);
        createCampaign(recurring(List.of(instanceA, instanceB)), 201);
        keeper.tick(now);
        verify(evolution, never()).addParticipant(anyString(), anyString(), anyString()); // há quem não se identifica

        keeper.tick(now.plusSeconds(901));
        verify(evolution).addParticipant(evolutionName(instanceA), "3@g.us", PHONE_B);
        promoter.tick(now.plusSeconds(902));
        verify(evolution, times(1)).promoteToAdmin(evolutionName(instanceA), "3@g.us", PHONE_B);
        assertThat(senderOfB()).isEqualTo("ADMIN ACTIVE");

        // Alguém tirou o cargo: a conferência seguinte percebe e ele é promovido de novo.
        when(evolution.groupMembers(evolutionName(instanceA), "3@g.us")).thenReturn(
                new GroupMembers(Map.of(PHONE_A, GroupRole.ADMIN, PHONE_B, GroupRole.MEMBER), true, 51));
        keeper.tick(now.plusSeconds(1000)); // ainda não é hora
        assertThat(senderOfB()).isEqualTo("ADMIN ACTIVE");
        keeper.tick(now.plusSeconds(1900));
        assertThat(senderOfB()).isEqualTo("MEMBER ACTIVE");
        promoter.tick(now.plusSeconds(1901));
        verify(evolution, times(2)).promoteToAdmin(evolutionName(instanceA), "3@g.us", PHONE_B);
        verify(evolution, times(1)).addParticipant(anyString(), anyString(), anyString());
    }

    @Test
    void campaignNumberBlockedByPrivacyEntersByInviteWithSpacedAttempts() throws Exception {
        Instant now = Instant.now();
        when(evolution.groupMembers(evolutionName(instanceA), "3@g.us"))
                .thenReturn(new GroupMembers(Map.of(PHONE_A, GroupRole.ADMIN), true, 50));
        when(evolution.addParticipant(anyString(), anyString(), anyString())).thenReturn(403);
        when(evolution.inviteCode(evolutionName(instanceA), "3@g.us")).thenReturn("CODE");
        Map<String, Object> b = recurring(List.of(instanceA, instanceB));
        String id = createCampaign(b, 201).at("/summary/id").asText();

        keeper.tick(now);
        verify(evolution).acceptInvite(evolutionName(instanceB), "CODE");
        assertThat(senderOfB()).isNull(); // só vale depois de confirmado no WhatsApp
        keeper.tick(now.plusSeconds(61)); // segunda tentativa
        keeper.tick(now.plusSeconds(122)); // espera 4 min
        verify(evolution, times(2)).addParticipant(anyString(), anyString(), anyString());

        // Salvar a campanha confere de novo na hora.
        update(id, b, 200);
        keeper.tick(now.plusSeconds(123));
        verify(evolution, times(3)).addParticipant(anyString(), anyString(), anyString());
        // Entrou: fica registrado.
        when(evolution.groupMembers(evolutionName(instanceA), "3@g.us")).thenReturn(
                new GroupMembers(Map.of(PHONE_A, GroupRole.ADMIN, PHONE_B, GroupRole.MEMBER), true, 51));
        keeper.tick(now.plusSeconds(190));
        assertThat(senderOfB()).isEqualTo("MEMBER ACTIVE");
    }

    private Map<String, Object> recurring(List<String> instances) {
        Map<String, Object> b = body(List.of(offerId), List.of(groupIds.get("Grupo Admins")), instances);
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 60);
        b.put("startAt", Instant.now().plusSeconds(7200).toString());
        return b;
    }

    private String senderOfB() {
        return jdbc.queryForList("""
                select role || ' ' || status from group_senders where group_id = ?::uuid and instance_id = ?::uuid""",
                String.class, groupIds.get("Grupo Admins"), instanceB).stream().findFirst().orElse(null);
    }

    @Test
    void loadIsSharedBetweenNumbersAndCapacityShowsUsageAndGroupsWithoutReserve() throws Exception {
        String mouse = createOffer("Mouse", null, "49.90");
        String first = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")),
                List.of(instanceA, instanceB)), 201).at("/summary/id").asText();
        runUntilQueued().forEach(processor::process);
        // Sem limpar os limites: o A está no intervalo entre mensagens, então o B envia já.
        String second = createCampaign(body(List.of(mouse), List.of(groupIds.get("Grupo Um")),
                List.of(instanceA, instanceB)), 201).at("/summary/id").asText();
        runUntilQueued().forEach(processor::process);
        assertThat(publications("campaignId=" + first).at("/items/0/instanceName").asText()).isEqualTo("Vendas A");
        assertThat(publications("campaignId=" + second).at("/items/0/instanceName").asText()).isEqualTo("Vendas B");

        // Campanhas únicas já concluídas: nenhum número está em campanha ativa.
        JsonNode c = read(mvc.perform(auth(get("/api/v1/reports/capacity"))));
        assertThat(c.get("level").asText()).isEqualTo("NO_NUMBERS");
        assertThat(c.get("peakPerDay").asInt()).isEqualTo(2);
        assertThat(c.get("numbers").findValuesAsText("sentToday")).containsExactly("1", "1");

        jdbc.update("update campaigns set status = 'ACTIVE' where id = ?::uuid", first);
        c = read(mvc.perform(auth(get("/api/v1/reports/capacity"))));
        assertThat(c.get("level").asText()).isEqualTo("OK");
        assertThat(c.get("needed").asInt()).isEqualTo(1);
        assertThat(c.get("activeGroups").asInt()).isEqualTo(3);
        assertThat(c.get("groupsFit").asInt()).isEqualTo(80); // (2 números − 1 de reserva) × 160 ÷ 2 ofertas por grupo
        assertThat(c.get("groupsWithoutReserve").asInt()).isEqualTo(2);
        assertThat(c.get("groupsAtRisk").findValuesAsText("onlyNumber")).containsExactly("Vendas A", "Vendas A");

        jdbc.update("update whatsapp_instances set status = 'DISCONNECTED' where id = ?::uuid", instanceA);
        c = read(mvc.perform(auth(get("/api/v1/reports/capacity"))));
        assertThat(c.get("level").asText()).isEqualTo("NO_RESERVE");
        assertThat(c.get("groupsWithoutNumber").asInt()).isEqualTo(2);

        Account stranger = TestApi.register(mvc, json, "Outra");
        JsonNode empty = read(mvc.perform(get("/api/v1/reports/capacity")
                .header(HttpHeaders.AUTHORIZATION, stranger.bearer())));
        assertThat(empty.get("numbers")).isEmpty();
        assertThat(empty.get("peakPerDay").asInt()).isZero();
    }

    @Test
    void restrictedNumberPausesCampaignWithoutSwitchingNumbers() throws Exception {
        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")),
                List.of(instanceA, instanceB)), 201).get("summary").get("id").asText();
        List<UUID> queued = runUntilQueued();
        jdbc.update("update whatsapp_instances set status = 'RESTRICTED' where id = ?::uuid", instanceA);
        queued.forEach(processor::process);

        verify(evolution, never()).sendText(anyString(), anyString(), anyString());
        JsonNode detail = read(mvc.perform(auth(get("/api/v1/campaigns/" + id))));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("PAUSED");
        assertThat(detail.at("/summary/pauseReason").asText()).contains("Vendas A");
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("PENDING");
        // Pausada: nada é enfileirado nem retomado enquanto o número estiver restringido
        assertThat(enqueuer.tick(Instant.now().plusSeconds(1))).isEmpty();
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/resume")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("instance-restricted"));
    }

    @Test
    void interruptedSendIsClosedAsFailureWithoutResending() throws Exception {
        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201)
                .get("summary").get("id").asText();
        runUntilQueued();
        jdbc.update("""
                update publications set status = 'PROCESSING', processing_at = now() - interval '10 minutes'
                 where campaign_id = ?::uuid""", id);
        assertThat(reaper.tick(Instant.now())).hasSize(1);
        JsonNode p = publications("campaignId=" + id).get("items").get(0);
        assertThat(p.get("status").asText()).isEqualTo("FAILED");
        assertThat(p.get("errorMessage").asText()).contains("não reenviamos");
        clearInvocations(evolution);
        assertThat(enqueuer.tick(Instant.now())).isEmpty();
        verify(evolution, never()).sendText(anyString(), anyString(), anyString());
    }

    @Test
    void scheduledPathRunsInsideTransactionAndQueueRoundTrips() throws Exception {
        String id = createCampaign(body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201)
                .get("summary").get("id").asText();
        planner.scheduledTick(); // chamada interna, como faz o agendador (sem proxy transacional)
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(1);

        queue.ensureGroup();
        queue.ensureGroup(); // grupo já existente não é erro
        UUID marker = UUID.randomUUID();
        queue.add(List.of(marker));
        List<PublicationQueue.Message> read = new ArrayList<>();
        for (int i = 0; i < 20 && read.stream().noneMatch(m -> marker.equals(m.publicationId())); i++) {
            read.addAll(queue.read("teste", 50, java.time.Duration.ofMillis(100)));
        }
        assertThat(read).extracting(PublicationQueue.Message::publicationId).contains(marker);
        read.forEach(m -> queue.ack(m.recordId()));
    }

    // ---- utilidades ----

    @Test
    void offerAddedToRunningCampaignEntersFromNextRun() throws Exception {
        Map<String, Object> b = body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("startAt", Instant.now().plusSeconds(60).toString());
        b.put("repeatEveryMinutes", 60);
        String id = createCampaign(b, 201).get("summary").get("id").asText();

        // Primeira execução só com a oferta original
        jdbc.update("update campaigns set next_run_at = now() - interval '1 second' where id = ?::uuid", id);
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(1);
        JsonNode listed = read(mvc.perform(auth(get("/api/v1/campaigns?view=SCHEDULED")))).get("items").get(0);
        assertThat(listed.get("editable").asBoolean()).isTrue();
        assertThat(listed.get("acceptsOffers").asBoolean()).isTrue();

        String novo = createOffer("Smartwatch", "299.90", "149.90");
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + novo + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.offersCount").value(2));
        // Repetir não duplica
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + novo + "\"}"))
            .andExpect(jsonPath("$.summary.offersCount").value(2));
        // A execução já feita não muda (termina com a oferta original); a próxima traz só a que ainda não saiu
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(1);
        enqueuer.tick(Instant.now()).forEach(processor::process);
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("SENT");
        clearThrottle();
        jdbc.update("update campaigns set next_run_at = now() - interval '1 second' where id = ?::uuid", id);
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(2);

        // Oferta inativa e campanha encerrada são recusadas
        String inativa = read(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer("Velha", "10.00", "5.00", "INACTIVE"))))
                .andExpect(status().isCreated())).get("id").asText();
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + inativa + "\"}"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("offer-inactive"));
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/cancel"))).andExpect(status().isOk());
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + novo + "\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void runningCampaignCanBeEditedWithoutPublishingOnSave() throws Exception {
        String mouse = createOffer("Mouse", null, "49.90");
        Map<String, Object> b = body(List.of(offerId, mouse),
                List.of(groupIds.get("Grupo Um"), groupIds.get("Grupo Dois")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("startAt", Instant.now().plusSeconds(60).toString());
        b.put("repeatEveryMinutes", 60);
        String id = createCampaign(b, 201).get("summary").get("id").asText();
        jdbc.update("""
                update campaigns set start_at = now() - interval '1 second', next_run_at = now() - interval '1 second'
                 where id = ?::uuid""", id);
        planner.tick(Instant.now());
        JsonNode before = read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).get("summary");
        assertThat(before.get("editable").asBoolean()).isTrue();
        assertThat(before.get("targets").findValuesAsText("name")).containsExactly("Grupo Dois", "Grupo Um");
        JsonNode listed = read(mvc.perform(auth(get("/api/v1/campaigns")))).get("items").get(0);
        assertThat(listed.get("targets")).isEqualTo(before.get("targets"));

        // Retira uma oferta e um grupo, mantendo o início (já passado): a próxima execução não muda
        b.put("name", "Editada");
        b.put("offerIds", List.of(offerId));
        b.put("groupIds", List.of(groupIds.get("Grupo Um")));
        b.put("startAt", Instant.ofEpochMilli(Instant.parse(before.get("startAt").asText()).toEpochMilli()).toString());
        JsonNode edited = update(id, b, 200).get("summary");
        assertThat(edited.get("name").asText()).isEqualTo("Editada");
        assertThat(edited.get("runCount").asInt()).isEqualTo(1);
        assertThat(edited.get("nextRunAt")).isEqualTo(before.get("nextRunAt"));
        // Das 4 pendentes, só continua a da oferta e do grupo que ficaram; salvar não gera publicações
        assertThat(statuses(publications("campaignId=" + id)))
                .containsExactlyInAnyOrder("PENDING", "CANCELLED", "CANCELLED", "CANCELLED");
        assertThat(planner.tick(Instant.now())).isZero();

        // Mudar a repetição recalcula a partir da última execução
        b.put("repeatEveryMinutes", 120);
        Instant next = Instant.parse(update(id, b, 200).at("/summary/nextRunAt").asText());
        assertThat(next).isBetween(Instant.now().plusSeconds(118 * 60), Instant.now().plusSeconds(120 * 60));

        // Término antes da próxima execução é recusado
        b.put("endAt", Instant.now().plusSeconds(600).toString());
        assertThat(update(id, b, 422).get("code").asText()).isEqualTo("invalid-schedule");
    }

    @Test
    void lateRunAfterEndCompletesCampaignInsteadOfPublishing() throws Exception {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("America/Sao_Paulo"));
        Map<String, Object> b = body(List.of(offerId), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 60);

        // Término já passou e a janela está aberta
        String late = createCampaign(b, 201).get("summary").get("id").asText();
        jdbc.update("""
                update campaigns set next_run_at = now() - interval '2 hours', end_at = now() - interval '1 hour'
                 where id = ?::uuid""", late);
        // Janela fechada: a próxima abertura (daqui a 2 h) fica depois do término (daqui a 1 h)
        b.put("windowStart", now.plusHours(2).format(DateTimeFormatter.ofPattern("HH:mm")));
        b.put("windowEnd", now.plusHours(4).format(DateTimeFormatter.ofPattern("HH:mm")));
        String closed = createCampaign(b, 201).get("summary").get("id").asText();
        jdbc.update("update campaigns set end_at = now() + interval '1 hour' where id = ?::uuid", closed);
        // No horário exato do término, a execução ainda vale
        b.remove("windowStart");
        b.remove("windowEnd");
        String onTime = createCampaign(b, 201).get("summary").get("id").asText();
        jdbc.update("update campaigns set end_at = now() - interval '5 seconds' where id = ?::uuid", onTime);

        planner.tick(Instant.now());

        for (String id : List.of(late, closed)) {
            JsonNode s = read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).get("summary");
            assertThat(s.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(s.hasNonNull("nextRunAt")).isFalse();
            assertThat(publications("campaignId=" + id).get("total").asInt()).isZero();
        }
        assertThat(publications("campaignId=" + onTime).get("total").asInt()).isEqualTo(1);
    }

    @Test
    void historyOrdersByDateSearchesAndCountsByStatus() throws Exception {
        String mouse = createOffer("Mouse 100% sem fio", null, "49.90");
        String id = createCampaign(body(List.of(offerId, mouse), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201)
                .get("summary").get("id").asText();
        planner.tick(Instant.now());
        jdbc.update("""
                update publications set status = 'SENT', sent_at = now() - interval '2 days'
                 where campaign_id = ?::uuid and offer_id = ?::uuid""", id, offerId);

        JsonNode all = publications("campaignId=" + id);
        assertThat(all.get("items").findValuesAsText("offerTitle")).containsExactly("Mouse 100% sem fio", "Fone Bluetooth");
        assertThat(all.at("/counts/SENT").asInt()).isEqualTo(1);
        assertThat(all.at("/counts/FAILED").asInt()).isZero();
        // A situação escolhida filtra a lista, mas não as contagens
        JsonNode sent = publications("status=SENT&campaignId=" + id);
        assertThat(sent.get("total").asInt()).isEqualTo(1);
        assertThat(sent.at("/counts/PENDING").asInt()).isEqualTo(1);
        JsonNode found = publications("search=MOUSE 100% &campaignId=" + id);
        assertThat(found.get("items").findValuesAsText("offerTitle")).containsExactly("Mouse 100% sem fio");
        // O período usa a data do envio
        assertThat(publications("campaignId=" + id + "&to=" + Instant.now().minusSeconds(86400)).get("total").asInt())
                .isEqualTo(1);
    }

    @Test
    void draftWithoutOffersIsSavedAndPublishesOnlyWithOffers() throws Exception {
        // Sem ofertas: só como rascunho, que aceita o que estiver faltando
        Map<String, Object> b = body(List.of(), List.of(), List.of());
        expectError(b, "groups-required");
        b = body(List.of(), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        expectError(b, "offers-required");
        Map<String, Object> bare = new LinkedHashMap<>(Map.of("name", "Só o nome", "scheduleType", "NOW",
                "intervalSeconds", 60, "draft", true));
        String bareId = createCampaign(bare, 201).at("/summary/id").asText();

        b.put("draft", true);
        JsonNode draft = createCampaign(b, 201).get("summary");
        String id = draft.get("id").asText();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("editable").asBoolean()).isTrue();
        assertThat(draft.get("acceptsOffers").asBoolean()).isTrue();
        assertThat(draft.hasNonNull("nextRunAt")).isFalse();
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isZero();
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/resume"))).andExpect(status().isConflict());

        // Incluir oferta não publica; publicar é explícito e exige oferta
        b.put("draft", false);
        assertThat(update(id, b, 422).get("code").asText()).isEqualTo("offers-required");
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"offerId\":\"" + offerId + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.summary.status").value("DRAFT"));
        b.put("offerIds", List.of(offerId));
        assertThat(update(id, b, 200).at("/summary/status").asText()).isEqualTo("ACTIVE");
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(1);

        // Publicada não volta a rascunho nem é excluída; rascunho pode ser excluído
        b.put("draft", true);
        update(id, b, 409);
        mvc.perform(auth(delete("/api/v1/campaigns/" + id))).andExpect(status().isConflict());
        Account other = TestApi.register(mvc, json, "Outra");
        mvc.perform(delete("/api/v1/campaigns/" + bareId).header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/v1/campaigns/" + bareId))).andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/v1/campaigns/" + bareId))).andExpect(status().isNotFound());
    }

    @Test
    void campaignWhoseOffersWereDeletedPausesInsteadOfRunningEmpty() throws Exception {
        String mouse = createOffer("Mouse", null, "49.90");
        Map<String, Object> b = body(List.of(offerId, mouse), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 60);
        String id = createCampaign(b, 201).at("/summary/id").asText();
        mvc.perform(auth(delete("/api/v1/offers/" + offerId))).andExpect(status().is2xxSuccessful());
        assertThat(read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).at("/summary/offersCount").asInt()).isEqualTo(1);
        mvc.perform(auth(delete("/api/v1/offers/" + mouse))).andExpect(status().is2xxSuccessful());

        planner.tick(Instant.now());
        JsonNode s = read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).get("summary");
        assertThat(s.get("status").asText()).isEqualTo("PAUSED");
        assertThat(s.get("runCount").asInt()).isZero();
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/resume")))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("offers-required"));
    }

    @Test
    void recurringCampaignPublishesInRoundsFromTheQueueRepeatingOnlyPinned() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            ids.add(createOffer("Oferta " + i, null, "10.00"));
        }
        Map<String, Object> b = body(ids, List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 30);
        // Sem limite de ofertas na campanha
        assertThat(createCampaign(b, 201).at("/summary/offersCount").asInt()).isEqualTo(25);
        jdbc.update("update campaigns set status = 'CANCELLED', next_run_at = null");

        b.put("offerIds", ids.subList(0, 4));
        b.put("offersPerRun", 2);
        b.put("pinnedOfferIds", List.of(ids.get(0)));
        String id = createCampaign(b, 201).at("/summary/id").asText();
        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 2");

        // Com a rodada em andamento, a próxima não começa
        jdbc.update("update campaigns set next_run_at = now() where id = ?::uuid", id);
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(2);

        // A espera conta a partir do fim da rodada
        sendAll(id);
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("SENT");
        JsonNode s = read(mvc.perform(auth(get("/api/v1/campaigns/" + id))));
        assertThat(Instant.parse(s.at("/summary/nextRunAt").asText()))
                .isBetween(Instant.now().plusSeconds(29 * 60), Instant.now().plusSeconds(30 * 60));
        assertThat(s.at("/offers/0/pinned").asBoolean()).isTrue();
        assertThat(s.at("/offers/0").hasNonNull("lastSentAt")).isTrue();
        assertThat(s.at("/offers/3").hasNonNull("lastSentAt")).isFalse();

        // Depois só o que falta da fila, mais a fixada (que repete mesmo tendo saído há pouco)
        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 3");
        sendAll(id);
        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 4");
        sendAll(id);
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/offers")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"offerId\":\"" + ids.get(4) + "\"}")).andExpect(status().isOk());
        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 5");
        sendAll(id);
        assertThat(statuses(publications("campaignId=" + id))).containsOnly("SENT");

        // Sem fixada e com a fila em dia, não há rodada nem publicações canceladas. A lista pode ser reordenada.
        b.put("offerIds", List.of(ids.get(3), ids.get(0), ids.get(4), ids.get(2), ids.get(1)));
        b.put("pinnedOfferIds", List.of());
        b.put("startAt", s.at("/summary/startAt").asText());
        update(id, b, 200);
        assertThat(round(id)).isEmpty();
        JsonNode idle = read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).get("summary");
        assertThat(idle.get("runCount").asInt()).isEqualTo(4);
        assertThat(Instant.parse(idle.get("nextRunAt").asText())).isAfter(Instant.now());

        // Passado o prazo para repetir, recomeça pelas publicadas há mais tempo
        jdbc.update("update publications set sent_at = sent_at - interval '13 hours' where campaign_id = ?::uuid", id);
        assertThat(round(id)).containsExactlyInAnyOrder("Oferta 2", "Oferta 3");
    }

    @Test
    void pinnedOffersTakeTurnsWithinTheirQuota() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            ids.add(createOffer("Oferta " + i, null, "10.00"));
        }
        Map<String, Object> b = body(ids, List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 30);
        b.put("offersPerRun", 3);
        b.put("pinnedOfferIds", ids.subList(0, 3));
        b.put("pinnedPerRun", 1);
        b.put("pinnedEveryRuns", 2);
        String id = createCampaign(b, 201).at("/summary/id").asText();

        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 4", "Oferta 5");
        sendAll(id);
        // Uma rodada sem fixadas, só com a fila; depois é a vez da fixada seguinte
        assertThat(round(id)).containsExactly("Oferta 6", "Oferta 7");
        sendAll(id);
        assertThat(round(id)).containsExactly("Oferta 2");
        sendAll(id);
        // Fila em dia: a próxima fixada espera o tempo de 2 rodadas
        assertThat(round(id)).isEmpty();
        jdbc.update("update publications set created_at = created_at - interval '61 minutes' where campaign_id = ?::uuid", id);
        assertThat(round(id)).containsExactly("Oferta 3");
        sendAll(id);

        // Cota maior que a rodada: sempre sobra lugar para a fila
        b.put("pinnedPerRun", 3);
        b.put("pinnedEveryRuns", 1);
        String other = createCampaign(b, 201).at("/summary/id").asText();
        jdbc.update("update publications set sent_at = sent_at - interval '13 hours' where campaign_id = ?::uuid", id);
        assertThat(round(other)).containsExactly("Oferta 1", "Oferta 2", "Oferta 4");
    }

    @Test
    void mixedRoundIsSentInThePlannedOrderShownOnScreen() throws Exception {
        List<String> ids = new ArrayList<>();
        for (String title : List.of("Motosserra Vulcan", "Motosserra Husqvarna", "Botina Chelsea", "Botina Country")) {
            ids.add(createOffer(title, null, "10.00"));
        }
        Map<String, Object> b = body(ids, List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 30);
        JsonNode created = createCampaign(b, 201);
        String id = created.at("/summary/id").asText();
        List<String> preview = new ArrayList<>();
        created.get("upcomingOfferIds").forEach(o -> preview.add(jdbc.queryForObject(
                "select title from offers where id = ?::uuid", String.class, o.asText())));

        List<String> planned = round(id);
        assertThat(planned).isEqualTo(preview).hasSize(4);
        for (int i = 1; i < planned.size(); i++) {
            assertThat(planned.get(i).split(" ")[0]).isNotEqualTo(planned.get(i - 1).split(" ")[0]);
        }
        // Uma por vez: a seguinte só entra na fila depois que a anterior termina
        for (String title : planned) {
            List<UUID> queued = enqueuer.tick(Instant.now());
            assertThat(queued).hasSize(1);
            assertThat(enqueuer.tick(Instant.now())).isEmpty();
            clearThrottle();
            processor.process(queued.getFirst());
            assertThat(jdbc.queryForObject("select offer_title from publications where id = ? and status = 'SENT'",
                    String.class, queued.getFirst())).isEqualTo(title);
        }
    }

    /** Executa a próxima rodada e devolve os títulos das publicações criadas, na ordem. */
    private List<String> round(String id) {
        int before = jdbc.queryForObject("select run_count from campaigns where id = ?::uuid", Integer.class, id);
        jdbc.update("update campaigns set next_run_at = now() - interval '1 second' where id = ?::uuid", id);
        planner.tick(Instant.now());
        return jdbc.queryForList("select offer_title from publications where campaign_id = ?::uuid and run_number > ? order by seq",
                String.class, id, before);
    }

    private void sendAll(String id) {
        enqueuer.tick(Instant.now());
        for (UUID p : jdbc.queryForList("select id from publications where campaign_id = ?::uuid and status = 'PENDING' order by seq",
                UUID.class, id)) {
            clearThrottle();
            processor.process(p);
        }
    }

    private JsonNode update(String id, Map<String, Object> body, int expected) throws Exception {
        return read(mvc.perform(auth(put("/api/v1/campaigns/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().is(expected)));
    }

    private List<UUID> runUntilQueued() {
        planner.tick(Instant.now());
        return enqueuer.tick(Instant.now());
    }

    private Map<String, Object> body(List<String> offers, List<String> groups, List<String> instances) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", "Campanha teste");
        b.put("offerIds", offers);
        b.put("groupIds", groups);
        b.put("instanceIds", instances);
        b.put("messageBody", "🔥 {titulo}\nDe ~R$ {preco_original}~\nPor *R$ {preco_promocional}*\n{link}");
        b.put("scheduleType", "NOW");
        b.put("intervalSeconds", 60);
        return b;
    }

    private JsonNode createCampaign(Map<String, Object> body, int expected) throws Exception {
        return read(mvc.perform(auth(post("/api/v1/campaigns")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().is(expected)));
    }

    private void expectError(Map<String, Object> body, String code) throws Exception {
        mvc.perform(auth(post("/api/v1/campaigns")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value(code));
    }

    private JsonNode publications(String query) throws Exception {
        return read(mvc.perform(auth(get("/api/v1/publications?" + query))));
    }

    private static List<String> statuses(JsonNode page) {
        List<String> list = new ArrayList<>();
        page.get("items").forEach(i -> list.add(i.get("status").asText()));
        return list;
    }

    @Test
    void sendsOfferImageInTheFormatChosenByTheCompany() throws Exception {
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(300, 500, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        String imageId = read(mvc.perform(auth(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .multipart("/api/v1/media").file(new org.springframework.mock.web.MockMultipartFile("file", "p.png", "image/png",
                        out.toByteArray())))).andExpect(status().isCreated())).get("id").asText();
        Map<String, Object> offer = offer("Jogo", "599.90", "469.90", "ACTIVE");
        offer.put("imageId", imageId);
        String withImage = read(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer))).andExpect(status().isCreated())).get("id").asText();
        var sent = org.mockito.ArgumentCaptor.forClass(byte[].class);

        // Padrão: quadrada, com a imagem inteira
        createCampaign(body(List.of(withImage), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201);
        runUntilQueued().forEach(processor::process);
        verify(evolution).sendImage(anyString(), eq("1@g.us"), sent.capture(), eq("image/jpeg"), eq("oferta.jpg"), anyString());
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(sent.getValue()));
        assertThat(image.getWidth()).isEqualTo(500);
        assertThat(image.getHeight()).isEqualTo(500);

        // Original
        mvc.perform(auth(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/settings"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"imageFormat\":\"ORIGINAL\"}")).andExpect(status().isOk());
        assertThat(read(mvc.perform(auth(get("/api/v1/settings")))).get("imageFormat").asText()).isEqualTo("ORIGINAL");
        clearThrottle();
        createCampaign(body(List.of(withImage), List.of(groupIds.get("Grupo Dois")), List.of(instanceA)), 201);
        runUntilQueued().forEach(processor::process);
        verify(evolution).sendImage(anyString(), eq("2@g.us"), sent.capture(), eq("image/png"), eq("oferta.png"), anyString());
        assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(sent.getValue())).getWidth()).isEqualTo(300);
    }

    @Test
    void storeIsCheckedBeforeSendingAndMissingProductGivesWayToTheNextInQueue() throws Exception {
        when(evolution.sendText(anyString(), anyString(), anyString())).thenReturn("WA");
        doNothing().when(shopee).verify(any());
        mvc.perform(auth(put("/api/v1/integrations/SHOPEE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credentialId\":\"12345678\",\"secret\":\"s\"}")).andExpect(status().isOk());
        String gone = shopeeOffer("Sumiu", 1);
        String changed = shopeeOffer("Mudou", 2);
        when(shopee.find(any(), eq("SHOPEE:9:1"))).thenReturn(Optional.empty());
        when(shopee.find(any(), eq("SHOPEE:9:2"))).thenReturn(Optional.of(shopeeProduct(2, "79.90")));

        Map<String, Object> b = body(List.of(gone, changed), List.of(groupIds.get("Grupo Um"), groupIds.get("Grupo Dois")),
                List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 60);
        b.put("offersPerRun", 1);
        b.put("mixOffers", false);
        String id = createCampaign(b, 201).at("/summary/id").asText();
        assertThat(round(id)).containsExactly("Sumiu", "Sumiu");
        sendAll(id);
        verify(evolution, never()).sendText(anyString(), anyString(), anyString());
        assertThat(find(publications("campaignId=" + id), "CANCELLED").get("errorMessage").asText())
                .contains("não existe mais na Shopee");
        JsonNode missing = read(mvc.perform(auth(get("/api/v1/offers?unavailable=true"))));
        assertThat(missing.get("total").asInt()).isEqualTo(1);
        assertThat(missing.at("/items/0/status").asText()).isEqualTo("INACTIVE");
        JsonNode inCampaign = read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).get("offers");
        assertThat(inCampaign.findValuesAsText("unavailableReason")).anyMatch(r -> r.contains("não existe mais na Shopee"));
        // A rodada não rendeu nada: a próxima da fila sai já, sem esperar 60 min
        JsonNode s = read(mvc.perform(auth(get("/api/v1/campaigns/" + id))));
        assertThat(Instant.parse(s.at("/summary/nextRunAt").asText())).isBeforeOrEqualTo(Instant.now());

        // A próxima vai com o preço da loja, consultada uma vez só para os dois grupos
        assertThat(round(id)).containsExactly("Mudou", "Mudou");
        sendAll(id);
        verify(evolution, times(2)).sendText(anyString(), anyString(), org.mockito.ArgumentMatchers.contains("*R$ 79,90*"));
        verify(shopee, times(1)).find(any(), eq("SHOPEE:9:2"));

        // O produto voltou: conferir na tela reativa a oferta
        when(shopee.find(any(), eq("SHOPEE:9:1"))).thenReturn(Optional.of(shopeeProduct(1, "50.00")));
        JsonNode back = read(mvc.perform(auth(post("/api/v1/offers/" + gone + "/store-check"))).andExpect(status().isOk()));
        assertThat(back.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(back.hasNonNull("unavailableReason")).isFalse();
        assertThat(back.get("promoPrice").decimalValue()).isEqualByComparingTo("50.00");
    }

    @Test
    void withoutStoreAnswerSendsOnlyWithARecentPrice() throws Exception {
        doNothing().when(shopee).verify(any());
        mvc.perform(auth(put("/api/v1/integrations/SHOPEE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credentialId\":\"12345678\",\"secret\":\"s\"}")).andExpect(status().isOk());
        when(shopee.find(any(), anyString())).thenThrow(new StoreException(StoreException.Reason.UNAVAILABLE, "Fora do ar."));
        String recent = shopeeOffer("Recente", 3);
        String old = shopeeOffer("Antiga", 4);
        jdbc.update("update offers set price_checked_at = now() - interval '30 hours' where id = ?::uuid", old);
        Map<String, Object> b = body(List.of(old, recent), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        String id = createCampaign(b, 201).at("/summary/id").asText();
        planner.tick(Instant.now());
        sendAll(id);
        verify(evolution, times(1)).sendText(anyString(), anyString(), org.mockito.ArgumentMatchers.contains("Recente"));
        JsonNode waiting = find(publications("campaignId=" + id), "PENDING");
        assertThat(waiting.get("offerTitle").asText()).isEqualTo("Antiga");
        assertThat(waiting.get("errorMessage").asText()).contains("Não foi possível conferir o preço");
        assertThat(jdbc.queryForObject("select status from offers where id = ?::uuid", String.class, old)).isEqualTo("ACTIVE");
    }

    @Test
    void campaignKeepsRunningAfterPartOfItsOffersIsDeletedInBulk() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            ids.add(createOffer("Oferta " + i, null, "10.00"));
        }
        Map<String, Object> b = body(ids, List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 30);
        b.put("offersPerRun", 2);
        b.put("mixOffers", false);
        String id = createCampaign(b, 201).at("/summary/id").asText();
        assertThat(round(id)).containsExactly("Oferta 1", "Oferta 2");
        // Uma já na fila de envio e outras que ainda viriam
        mvc.perform(auth(post("/api/v1/offers/bulk-delete")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("ids", List.of(ids.get(0), ids.get(2), ids.get(3))))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(3));
        sendAll(id);
        JsonNode pubs = publications("campaignId=" + id);
        assertThat(statuses(pubs)).containsExactlyInAnyOrder("CANCELLED", "SENT");
        assertThat(find(pubs, "CANCELLED").get("errorMessage").asText()).contains("excluída");
        JsonNode detail = read(mvc.perform(auth(get("/api/v1/campaigns/" + id))).andExpect(status().isOk()));
        assertThat(detail.get("offers")).hasSize(2);
        assertThat(round(id)).containsExactly("Oferta 5");
    }

    @Test
    void cloneRepublishesProductsFromWatchedGroupsWithTheCompanyLinkAndStoresNothing() throws Exception {
        Map<String, Object> b = body(List.of(), List.of(groupIds.get("Grupo Um")), List.of(instanceA));
        b.put("scheduleType", "CLONE");
        b.put("offersPerRun", 2);
        b.put("sourceGroupIds", List.of(groupIds.get("Grupo Um")));
        expectError(b, "source-is-target");
        b.put("sourceGroupIds", List.of());
        expectError(b, "sources-required");
        b.put("sourceGroupIds", List.of(groupIds.get("Grupo Dois")));
        expectError(b, "store-not-connected");
        doNothing().when(shopee).verify(any());
        mvc.perform(auth(put("/api/v1/integrations/SHOPEE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credentialId\":\"12345678\",\"secret\":\"s\"}")).andExpect(status().isOk());
        JsonNode created = createCampaign(b, 201);
        String id = created.at("/summary/id").asText();
        assertThat(created.at("/sources/0/name").asText()).isEqualTo("Grupo Dois");
        assertThat(created.at("/summary/editable").asBoolean()).isTrue();
        assertThat(created.at("/summary/acceptsOffers").asBoolean()).isFalse();
        planner.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isZero();

        // Só o número que acompanha o grupo passa a receber mensagens, com segredo novo.
        listeners.tick();
        listeners.tick();
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<Map<String, String>> headers = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(evolution, times(1)).setWebhook(eq(evolutionName(instanceA)), anyString(), headers.capture(), eq(true));
        verify(evolution, never()).setWebhook(eq(evolutionName(instanceB)), anyString(), any(), eq(true));
        String secret = headers.getValue().values().iterator().next();

        long offersBefore = jdbc.queryForObject("select count(*) from offers", Long.class);
        when(shopee.resolve("https://s.shopee.com.br/deles")).thenReturn(Optional.of("SHOPEE:9:7"));
        when(shopee.find(any(), eq("SHOPEE:9:7"))).thenReturn(Optional.of(shopeeProduct(7, "79.90")),
                Optional.of(shopeeProduct(7, "69.90")));
        String text = "Corre! R$ 10 https://s.shopee.com.br/deles\nEntre: https://chat.whatsapp.com/abc";
        assertThat(message(secret, "9@g.us", false, text)).isEqualTo("ignored");   // grupo não acompanhado
        assertThat(message(secret, "5511@s.whatsapp.net", false, text)).isEqualTo("ignored"); // conversa particular
        assertThat(message(secret, "2@g.us", true, text)).isEqualTo("ignored");    // enviada pelo próprio número
        assertThat(message(secret, "2@g.us", false, "bom dia")).isEqualTo("ignored");
        assertThat(message(secret, "2@g.us", false, text)).isEqualTo("processed");
        assertThat(jdbc.queryForList("select link from clone_links where campaign_id = ?::uuid", String.class, id))
                .containsExactly("https://s.shopee.com.br/deles");

        collector.tick(Instant.now());
        assertThat(jdbc.queryForObject("select count(*) from clone_links where campaign_id = ?::uuid", Long.class, id)).isZero();
        sendAll(id);
        // Preço e link do momento do envio, não os do concorrente nem os da análise.
        verify(evolution, times(1)).sendText(eq(evolutionName(instanceA)), eq("1@g.us"), org.mockito.ArgumentMatchers.argThat(
                t -> t.contains("*R$ 69,90*") && t.contains("https://s.shopee.com.br/x7") && !t.contains("deles")));
        assertThat(jdbc.queryForObject("select count(*) from offers", Long.class)).isEqualTo(offersBefore);
        assertThat(read(mvc.perform(auth(get("/api/v1/campaigns/" + id)))).at("/summary/status").asText()).isEqualTo("ACTIVE");

        // O mesmo produto não se repete; o que acabou não é enviado; o limite por hora vale.
        message(secret, "2@g.us", false, text + " de novo");
        collector.tick(Instant.now());
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(1);
        when(shopee.resolve("https://s.shopee.com.br/b")).thenReturn(Optional.of("SHOPEE:9:8"));
        when(shopee.find(any(), eq("SHOPEE:9:8"))).thenReturn(Optional.of(shopeeProduct(8, "5.00")), Optional.empty());
        message(secret, "2@g.us", false, "https://s.shopee.com.br/b");
        collector.tick(Instant.now());
        clearThrottle();
        sendAll(id);
        assertThat(find(publications("campaignId=" + id), "CANCELLED").get("errorMessage").asText()).contains("não está mais à venda");
        for (String[] x : new String[][] {{"c", "9"}, {"d", "10"}}) {
            when(shopee.resolve("https://s.shopee.com.br/" + x[0])).thenReturn(Optional.of("SHOPEE:9:" + x[1]));
            when(shopee.find(any(), eq("SHOPEE:9:" + x[1]))).thenReturn(Optional.of(shopeeProduct(Integer.parseInt(x[1]), "5.00")));
            message(secret, "2@g.us", false, "https://s.shopee.com.br/" + x[0]);
            collector.tick(Instant.now());
        }
        assertThat(publications("campaignId=" + id).get("total").asInt()).isEqualTo(3); // 2 por hora, sem contar a cancelada

        // Editar mantém a fila; parada na fila por horas, não sai; pausada, deixa de acompanhar.
        mvc.perform(auth(put("/api/v1/campaigns/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(b))).andExpect(status().isOk());
        assertThat(statuses(publications("campaignId=" + id))).contains("PENDING");
        jdbc.update("update publications set created_at = now() - interval '4 hours' where status = 'PENDING' and campaign_id = ?::uuid", id);
        clearThrottle();
        sendAll(id);
        assertThat(statuses(publications("campaignId=" + id))).containsExactlyInAnyOrder("SENT", "CANCELLED", "CANCELLED");
        mvc.perform(auth(post("/api/v1/campaigns/" + id + "/pause"))).andExpect(status().isOk());
        listeners.tick();
        verify(evolution, times(1)).setWebhook(eq(evolutionName(instanceA)), anyString(), any(), eq(false));
    }

    @Test
    void cloneOfMercadoLivreCreatesOneOwnLinkForAllGroupsAndReadsThePriceFromIt() throws Exception {
        String own = "https://meli.la/1novoXY";
        String page = "https://www.mercadolivre.com.br/fone/p/MLB777";
        Map<String, Object> o = offer("Amostra", null, "10.00", "ACTIVE");
        o.putAll(Map.of("productUrl", "https://meli.la/2abcDEF", "sourceKey", "MERCADO_LIVRE:MLB123456",
                "sourceUrl", "https://www.mercadolivre.com.br/p/MLB123456"));
        mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(o)))
                .andExpect(status().isCreated());
        when(meli.tagOf(anyString())).thenReturn(Optional.of("loja"));
        when(meli.createLink(any(), anyString())).thenReturn(own);
        mvc.perform(auth(put("/api/v1/integrations/MERCADO_LIVRE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credentialId\":\"sessao\",\"secret\":\"_csrf=x\"}")).andExpect(status().isOk());
        clearInvocations(meli);
        when(meli.findByLink("https://meli.la/deles1", null)).thenReturn(meliProduct("99.00", page));
        when(meli.findByLink(own, "MERCADO_LIVRE:MLB777")).thenReturn(meliProduct("89.00", page));

        Map<String, Object> b = body(List.of(), List.of(groupIds.get("Grupo Um"), groupIds.get("Grupo Dois")), List.of(instanceA));
        b.putAll(Map.of("scheduleType", "CLONE", "offersPerRun", 5, "sourceGroupIds", List.of(groupIds.get("Grupo Admins"))));
        String id = createCampaign(b, 201).at("/summary/id").asText();
        // Loja não conectada: o link da Shopee é ignorado.
        for (String link : List.of("https://meli.la/deles1", "https://s.shopee.com.br/x")) {
            jdbc.update("insert into clone_links (campaign_id, link) values (?::uuid, ?)", id, link);
        }
        collector.tick(Instant.now());
        assertThat(jdbc.queryForObject("select count(*) from clone_links where campaign_id = ?::uuid", Long.class, id)).isZero();
        for (int i = 0; i < 2; i++) {
            clearThrottle();
            sendAll(id);
        }
        assertThat(statuses(publications("campaignId=" + id))).containsExactly("SENT", "SENT");
        verify(evolution, times(2)).sendText(anyString(), anyString(), org.mockito.ArgumentMatchers.argThat(
                t -> t.contains("*R$ 89,00*") && t.contains(own) && !t.contains("deles1")));
        verify(meli, times(1)).createLink(any(), eq(page));
    }

    @Autowired com.grupix.campaign.worker.CouponExpirer expirer;

    @Test
    void couponGoesOutInACampaignWithItsOwnTextAndLeavesWhenItExpires() throws Exception {
        String until = Instant.now().plusSeconds(86_400).toString();
        // Link meli.la: não pode ser conferido como produto.
        Map<String, Object> c = new java.util.HashMap<>(Map.of("title", "R$ 20 OFF", "coupon", "CASA20",
                "productUrl", "https://meli.la/2abcDEF", "minPurchase", "99.00", "validUntil", until));
        String coupon = read(mvc.perform(auth(post("/api/v1/coupons")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(c))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.marketplace").value("MERCADO_LIVRE"))).get("id").asText();
        mvc.perform(auth(get("/api/v1/offers"))).andExpect(jsonPath("$.items[*].id").value(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.hasItem(coupon))));
        mvc.perform(auth(get("/api/v1/offers?coupons=true"))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(auth(post("/api/v1/offers/" + coupon + "/price")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"promoPrice\":10}")).andExpect(status().isNotFound());
        clearInvocations(meli);

        String id = createCampaign(body(List.of(coupon), List.of(groupIds.get("Grupo Um")), List.of(instanceA)), 201)
                .at("/summary/id").asText();
        runUntilQueued().forEach(processor::process);
        assertThat(statuses(publications("campaignId=" + id))).containsExactly("SENT");
        verify(evolution).sendText(anyString(), anyString(), org.mockito.ArgumentMatchers.argThat(t ->
                t.contains("*CUPOM Mercado Livre*") && t.contains("*CASA20*") && t.contains("a partir de R$ 99,00")
                        && t.contains("Válido até") && !t.contains("Por *R$")));
        org.mockito.Mockito.verifyNoInteractions(meli);

        // Venceu com o envio na fila: não sai, e o cupom fica inativo.
        String second = createCampaign(body(List.of(coupon), List.of(groupIds.get("Grupo Dois")), List.of(instanceA)), 201)
                .at("/summary/id").asText();
        List<UUID> queued = runUntilQueued();
        jdbc.update("update offers set valid_until = now() - interval '1 second' where id = ?::uuid", coupon);
        queued.forEach(processor::process);
        assertThat(publications("campaignId=" + second).at("/items/0/errorMessage").asText()).contains("O cupom venceu");
        expirer.tick();
        mvc.perform(auth(get("/api/v1/offers/" + coupon))).andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.unavailableReason").value("O cupom venceu."));
        c.put("validUntil", Instant.now().minusSeconds(5).toString());
        mvc.perform(auth(put("/api/v1/coupons/" + coupon)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(c))).andExpect(jsonPath("$.code").value("coupon-expired"));
        c.put("validUntil", until);
        mvc.perform(auth(put("/api/v1/coupons/" + coupon)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(c))).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(auth(put("/api/v1/coupons/" + offerId)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(c))).andExpect(status().isNotFound());
    }

    private static StoreProduct meliProduct(String price, String page) {
        return new StoreProduct("MERCADO_LIVRE:MLB777", "Fone", new java.math.BigDecimal(price), null, null, null, true, null,
                page, null, null, null);
    }

    private String message(String secret, String jid, boolean fromMe, String text) throws Exception {
        Map<String, Object> event = Map.of("event", "messages.upsert", "instance", evolutionName(instanceA), "data", Map.of(
                "key", Map.of("remoteJid", jid, "fromMe", fromMe, "id", UUID.randomUUID().toString()),
                "messageTimestamp", Instant.now().getEpochSecond(), "message", Map.of("imageMessage", Map.of("caption", text))));
        return read(mvc.perform(post("/webhooks/evolution/" + instanceA)
                .header(com.grupix.whatsapp.WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(event))).andExpect(status().isOk()))
                .get("result").asText();
    }

    /** Conferida há 1 h: precisa de nova consulta antes do envio, mas o preço ainda é recente. */
    private String shopeeOffer(String title, int item) throws Exception {
        Map<String, Object> o = offer(title, null, "99.90", "ACTIVE");
        o.put("productUrl", "https://s.shopee.com.br/x" + item);
        o.put("sourceKey", "SHOPEE:9:" + item);
        o.put("sourceUrl", "https://shopee.com.br/product/9/" + item);
        String id = read(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(o))).andExpect(status().isCreated())).get("id").asText();
        jdbc.update("update offers set price_checked_at = now() - interval '1 hour' where id = ?::uuid", id);
        return id;
    }

    private static StoreProduct shopeeProduct(int item, String price) {
        return new StoreProduct("SHOPEE:9:" + item, "Produto", new java.math.BigDecimal(price), null, null, null, true, null,
                "https://shopee.com.br/product/9/" + item, "https://s.shopee.com.br/x" + item, null, null);
    }

    private static JsonNode find(JsonNode page, String status) {
        for (JsonNode i : page.get("items")) {
            if (i.get("status").asText().equals(status)) {
                return i;
            }
        }
        throw new AssertionError("sem publicação " + status);
    }

    private Map<String, Object> offer(String title, String original, String promo, String status) {
        Map<String, Object> o = new HashMap<>();
        o.put("title", title);
        o.put("originalPrice", original);
        o.put("promoPrice", promo);
        o.put("productUrl", "https://www.amazon.com.br/dp/B0TESTE");
        o.put("status", status);
        return o;
    }

    private String createOffer(String title, String original, String promo) throws Exception {
        return read(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer(title, original, promo, "ACTIVE"))))
                .andExpect(status().isCreated())).get("id").asText();
    }

    private void activate(String... names) throws Exception {
        for (String n : names) {
            mvc.perform(auth(patch("/api/v1/groups/" + groupIds.get(n))).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\":true}")).andExpect(status().isOk());
        }
    }

    private void clearThrottle() {
        for (String i : List.of(instanceA, instanceB)) {
            redis.delete(List.of("pub:next:" + i, "pub:lock:" + i));
        }
    }

    private String createInstance(String name) throws Exception {
        return read(mvc.perform(auth(post("/api/v1/whatsapp/instances")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name)))).andExpect(status().isCreated()))
                .get("id").asText();
    }

    private static String evolutionName(String instanceId) {
        return "gx-" + instanceId.replace("-", "");
    }

    private void markConnected(String id, String phone) {
        jdbc.update("update whatsapp_instances set status = 'CONNECTED', phone_number = ? where id = ?::uuid", phone, id);
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header(HttpHeaders.AUTHORIZATION, account.bearer());
    }
}
