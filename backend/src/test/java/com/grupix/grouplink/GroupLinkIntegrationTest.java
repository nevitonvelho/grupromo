package com.grupix.grouplink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.campaign.worker.CampaignPlanner;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Links de convite com rotação: criação do 1º grupo, preparo do próximo, troca do destino e campanhas. */
@IntegrationTest
class GroupLinkIntegrationTest {

    static final String PHONE_A = "5511933330000";
    static final String PHONE_B = "5511944440000";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EvolutionApiClient evolution;
    @Autowired JdbcTemplate jdbc;
    @Autowired GroupLinkRotator rotator;
    @Autowired GroupSettingsApplier applier;
    @Autowired CampaignPlanner planner;

    Account account;
    String instanceA;
    String instanceB;
    Map<String, String> groupIds = new HashMap<>();
    Instant clock = Instant.now();

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("update group_links set enabled = false");
        jdbc.update("update campaigns set status = 'CANCELLED', next_run_at = null where status in ('ACTIVE', 'PAUSED')");
        reset(evolution);
        when(evolution.webhookUrl(anyString())).thenAnswer(i -> "http://backend:8080/webhooks/evolution/" + i.getArgument(0));
        account = TestApi.register(mvc, json, "Links");
        instanceA = createInstance("Principal");
        instanceB = createInstance("Apoio");
        markConnected(instanceA, PHONE_A);
        markConnected(instanceB, PHONE_B);
        when(evolution.fetchGroups(evolutionName(instanceA))).thenReturn(List.of(
                new GroupInfo("100@g.us", "Promo VIP", 300, false, Map.of(PHONE_A, GroupRole.ADMIN)),
                new GroupInfo("200@g.us", "Outro", 30, false, Map.of())));
        when(evolution.fetchGroups(evolutionName(instanceB))).thenReturn(List.of());
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        for (JsonNode g : read(mvc.perform(auth(get("/api/v1/groups?size=100")))).get("items")) {
            groupIds.put(g.get("name").asText(), g.get("id").asText());
        }
    }

    @Test
    void createsFirstGroupPreparesNextAndSwitchesLinkAtLimit() throws Exception {
        when(evolution.createGroup(eq(evolutionName(instanceA)), eq("Ofertas Tech #01"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("301@g.us", "Ofertas Tech #01", 2, false, Map.of(PHONE_A, GroupRole.SUPERADMIN)));
        when(evolution.inviteCode(evolutionName(instanceA), "301@g.us")).thenReturn("CODE01");

        Map<String, Object> body = link("Ofertas Tech");
        body.put("description", "Só ofertas");
        body.put("participantInstanceIds", List.of(instanceB));
        body.put("promoteParticipants", true);
        body.put("membersInvite", true);
        JsonNode created = read(mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()));
        String id = created.at("/link/id").asText();
        String slug = created.at("/link/slug").asText();
        assertThat(slug).startsWith("ofertas-tech-");
        assertThat(created.at("/link/publicUrl").asText()).endsWith("/g/" + slug);
        assertThat(created.at("/link/current/name").asText()).isEqualTo("Ofertas Tech #01");
        // O número escolhido entra como participante (o WhatsApp exige ao menos um) e vira admin, pois foi pedido
        verify(evolution).createGroup(evolutionName(instanceA), "Ofertas Tech #01", "Só ofertas", List.of(PHONE_B), true);
        verify(evolution).setGroupAnnouncement(evolutionName(instanceA), "301@g.us", true);
        verify(evolution).setGroupLocked(evolutionName(instanceA), "301@g.us", true);
        verify(evolution).setGroupMembersInvite(evolutionName(instanceA), "301@g.us", true);
        assertThat(created.at("/link/membersInvite").asBoolean()).isTrue();
        JsonNode group = groupByName("Ofertas Tech #01");
        assertThat(group.get("active").asBoolean()).isTrue();
        assertThat(group.get("senders")).hasSize(2);

        mvc.perform(get("/g/" + slug)).andExpect(status().isFound())
            .andExpect(header().string(HttpHeaders.LOCATION, "https://chat.whatsapp.com/CODE01"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        // Abaixo do gatilho: nada muda
        when(evolution.groupInfo(evolutionName(instanceA), "301@g.us"))
                .thenReturn(new GroupInfo("301@g.us", "Ofertas Tech #01", 940, true, null));
        tick();
        verify(evolution, never()).createGroup(anyString(), eq("Ofertas Tech #02"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());

        // Atingiu o gatilho: o #02 é criado e fica preparado; o link ainda leva ao #01
        when(evolution.groupInfo(evolutionName(instanceA), "301@g.us"))
                .thenReturn(new GroupInfo("301@g.us", "Ofertas Tech #01", 955, true, null));
        when(evolution.createGroup(eq(evolutionName(instanceA)), eq("Ofertas Tech #02"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("302@g.us", "Ofertas Tech #02", 2, false, null));
        when(evolution.inviteCode(evolutionName(instanceA), "302@g.us")).thenReturn("CODE02");
        tick();
        JsonNode detail = read(mvc.perform(auth(get("/api/v1/group-links/" + id))));
        assertThat(detail.at("/groups/1/state").asText()).isEqualTo("PREPARED");
        assertThat(detail.at("/link/current/participantsCount").asInt()).isEqualTo(955);
        mvc.perform(get("/g/" + slug)).andExpect(header().string(HttpHeaders.LOCATION, "https://chat.whatsapp.com/CODE01"));

        // Campanha com o link: publica no atual, não no preparado (ainda vazio)
        String offerId = createOffer();
        String campaignId = createCampaign(offerId, id);
        planner.tick(Instant.now());
        assertThat(groupNamesOf(campaignId)).containsExactly("Ofertas Tech #01");

        // No limite: o link passa para o #02
        when(evolution.groupInfo(evolutionName(instanceA), "301@g.us"))
                .thenReturn(new GroupInfo("301@g.us", "Ofertas Tech #01", 991, true, null));
        tick();
        mvc.perform(get("/g/" + slug)).andExpect(header().string(HttpHeaders.LOCATION, "https://chat.whatsapp.com/CODE02"));
        detail = read(mvc.perform(auth(get("/api/v1/group-links/" + id))));
        assertThat(detail.at("/groups/0/state").asText()).isEqualTo("FULL");
        assertThat(detail.at("/groups/1/state").asText()).isEqualTo("CURRENT");
        assertThat(detail.at("/link/clicks").asInt()).isEqualTo(3);
        assertThat(detail.at("/link/lastError").isMissingNode()).isTrue(); // sem erro (nulos são omitidos)

        // A próxima execução da campanha já inclui o grupo novo, sem editar a campanha
        jdbc.update("update publications set status = 'SENT', sent_at = now() where campaign_id = ?::uuid", campaignId);
        jdbc.update("update campaigns set next_run_at = now() - interval '1 second' where id = ?::uuid", campaignId);
        planner.tick(Instant.now());
        assertThat(groupNamesOf(campaignId)).contains("Ofertas Tech #02");
    }

    @Test
    void usesExistingGroupWhenNumberIsAdminAndValidates() throws Exception {
        // Número não é admin do grupo "Outro"
        Map<String, Object> body = link("Outro");
        body.put("existingGroupId", groupIds.get("Outro"));
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("not-group-admin"));

        // Limites incoerentes
        body = link("Promo");
        body.put("prepareAt", 995);
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("invalid-limits"));

        // Grupo existente em que o número é admin: vira o #1 da sequência; o próximo é "Promo VIP #02"
        when(evolution.inviteCode(evolutionName(instanceA), "100@g.us")).thenReturn("VIP1");
        body = link("Promo VIP");
        body.put("existingGroupId", groupIds.get("Promo VIP"));
        body.put("slug", "promo-vip");
        JsonNode created = read(mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()));
        assertThat(created.at("/link/current/name").asText()).isEqualTo("Promo VIP");
        assertThat(created.at("/link/nextSeq").asInt()).isEqualTo(2);
        verify(evolution, never()).createGroup(anyString(), anyString(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        mvc.perform(get("/g/promo-vip")).andExpect(header().string(HttpHeaders.LOCATION, "https://chat.whatsapp.com/VIP1"));

        // Endereço repetido
        body = link("Outro nome");
        body.put("slug", "promo-vip");
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("slug-in-use"));

        // Desativado: o link público para de funcionar; outra empresa não vê o link
        String id = created.at("/link/id").asText();
        mvc.perform(auth(patch("/api/v1/group-links/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}")).andExpect(status().isOk());
        mvc.perform(get("/g/promo-vip")).andExpect(status().isNotFound());
        mvc.perform(get("/g/nao-existe")).andExpect(status().isNotFound());
        Account other = TestApi.register(mvc, json, "Outra");
        mvc.perform(get("/api/v1/group-links/" + id).header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(status().isNotFound());

        // Excluir mantém o grupo como grupo avulso
        mvc.perform(auth(delete("/api/v1/group-links/" + id))).andExpect(status().isNoContent());
        assertThat(groupByName("Promo VIP").get("id").asText()).isEqualTo(groupIds.get("Promo VIP"));
    }

    @Test
    void requiresAnotherParticipantToCreateGroups() throws Exception {
        // Outro número conectado NÃO entra sozinho: precisa ser escolhido
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(link("Sozinho"))))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("participants-required"));

        Map<String, Object> body = link("Com telefone");
        body.put("extraPhones", List.of("5546999990000"));
        when(evolution.createGroup(anyString(), eq("Com telefone #01"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("401@g.us", "Com telefone #01", 2, false, null));
        when(evolution.inviteCode(anyString(), eq("401@g.us"))).thenReturn("TEL1");
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated());
        // Sem pedir, ninguém vira administrador
        verify(evolution).createGroup(evolutionName(instanceA), "Com telefone #01", null, List.of("5546999990000"), false);

        // Número da empresa escolhido como participante, sem promover: fica como membro
        Map<String, Object> member = link("Com membro");
        member.put("participantInstanceIds", List.of(instanceB));
        when(evolution.createGroup(anyString(), eq("Com membro #01"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("402@g.us", "Com membro #01", 2, false, null));
        when(evolution.inviteCode(anyString(), eq("402@g.us"))).thenReturn("MEM1");
        mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(member))).andExpect(status().isCreated());
        verify(evolution).createGroup(evolutionName(instanceA), "Com membro #01", null, List.of(PHONE_B), false);
        JsonNode senders = groupByName("Com membro #01").get("senders");
        assertThat(senders).hasSize(2);
        senders.forEach(sn -> assertThat(sn.get("role").asText())
                .isEqualTo(sn.get("instanceId").asText().equals(instanceB) ? "MEMBER" : "SUPERADMIN"));
    }

    @Test
    void numbersGroupsFromChosenStartWithNumberBeforeName() throws Exception {
        Map<String, Object> body = link("Achadinhos");
        body.put("participantInstanceIds", List.of(instanceB));
        body.put("numberPosition", "PREFIX");
        body.put("startSeq", 10);
        when(evolution.createGroup(anyString(), eq("#10 Achadinhos"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("510@g.us", "#10 Achadinhos", 2, false, null));
        when(evolution.inviteCode(anyString(), eq("510@g.us"))).thenReturn("N10");
        JsonNode created = read(mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()));
        assertThat(created.at("/link/current/name").asText()).isEqualTo("#10 Achadinhos");
        assertThat(created.at("/link/current/seq").asInt()).isEqualTo(10);
        assertThat(created.at("/link/nextSeq").asInt()).isEqualTo(11);

        when(evolution.groupInfo(anyString(), eq("510@g.us"))).thenReturn(new GroupInfo("510@g.us", "#10 Achadinhos", 960, true, null));
        when(evolution.createGroup(anyString(), eq("#11 Achadinhos"), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new GroupInfo("511@g.us", "#11 Achadinhos", 2, false, null));
        when(evolution.inviteCode(anyString(), eq("511@g.us"))).thenReturn("N11");
        tick();
        verify(evolution).createGroup(evolutionName(instanceA), "#11 Achadinhos", null, List.of(PHONE_B), false);

        // Depois de criado, o número inicial não muda a sequência; a posição vale para os próximos
        String id = created.at("/link/id").asText();
        body.put("startSeq", 50);
        body.put("numberPosition", "SUFFIX");
        JsonNode updated = read(mvc.perform(auth(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/group-links/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isOk()));
        assertThat(updated.at("/link/startSeq").asInt()).isEqualTo(10);
        assertThat(updated.at("/link/nextSeq").asInt()).isEqualTo(12);
        assertThat(updated.at("/link/numberPosition").asText()).isEqualTo("SUFFIX");
    }

    @Test
    void appliesSettingsToExistingGroupsOnlyWhenAsked() throws Exception {
        Map<String, Object> body = link("Antigo");
        body.put("participantInstanceIds", List.of(instanceB));
        body.put("numberPosition", "PREFIX");
        for (int i = 1; i <= 2; i++) {
            String jid = "60" + i + "@g.us";
            String subject = "#0" + i + " Antigo";
            when(evolution.createGroup(anyString(), eq(subject), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                    .thenReturn(new GroupInfo(jid, subject, 2, false, null));
            when(evolution.inviteCode(anyString(), eq(jid))).thenReturn("R" + i);
        }
        JsonNode created = read(mvc.perform(auth(post("/api/v1/group-links")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()));
        String id = created.at("/link/id").asText();
        when(evolution.groupInfo(anyString(), eq("601@g.us"))).thenReturn(new GroupInfo("601@g.us", "#01 Antigo", 960, true, null));
        tick();

        // Sem pedir, os grupos existentes ficam como estão
        body.put("name", "Novo");
        assertThat(update(id, body).at("/groups/0/pendingSettings")).isEmpty();

        // Vale também com o nome já salvo antes; um grupo por rodada
        body.put("description", "Regras");
        body.put("onlyAdmins", false);
        body.put("applyToExisting", List.of("NAME", "DESCRIPTION", "PICTURE", "ONLY_ADMINS", "ONLY_ADMINS_EDIT", "MEMBERS_INVITE"));
        body.put("membersInvite", true);
        body.put("onlyAdminsEdit", false); // sem foto no link: ignorada
        JsonNode updated = update(id, body);
        for (int i = 0; i < 2; i++) {
            assertThat(updated.at("/groups/" + i + "/pendingSettings").toString())
                    .isEqualTo("[\"NAME\",\"DESCRIPTION\",\"ONLY_ADMINS\",\"ONLY_ADMINS_EDIT\",\"MEMBERS_INVITE\"]");
        }
        Instant now = Instant.now();
        applier.tick(now);
        verify(evolution).setGroupSubject(evolutionName(instanceA), "601@g.us", "#01 Novo");
        verify(evolution).setGroupDescription(evolutionName(instanceA), "601@g.us", "Regras");
        verify(evolution).setGroupAnnouncement(evolutionName(instanceA), "601@g.us", false);
        verify(evolution).setGroupLocked(evolutionName(instanceA), "601@g.us", false);
        verify(evolution).setGroupMembersInvite(evolutionName(instanceA), "601@g.us", true);
        verify(evolution, never()).setGroupSubject(anyString(), eq("602@g.us"), anyString());

        // Falha: informa o erro e tenta de novo depois
        org.mockito.Mockito.doThrow(new EvolutionException(400, "x")).doNothing()
                .when(evolution).setGroupSubject(anyString(), eq("602@g.us"), anyString());
        applier.tick(now);
        JsonNode second = detail(id).at("/groups/1");
        assertThat(second.get("name").asText()).isEqualTo("#02 Antigo");
        // o que deu certo não é refeito
        assertThat(second.get("pendingSettings").toString()).isEqualTo("[\"NAME\"]");
        assertThat(second.get("settingsError").asText()).contains("administrador");
        applier.tick(now.plusSeconds(61));
        JsonNode groups = detail(id).get("groups");
        assertThat(groups.get(0).get("name").asText()).isEqualTo("#01 Novo");
        assertThat(groups.get(1).get("name").asText()).isEqualTo("#02 Novo");
        assertThat(groups.get(1).get("pendingSettings")).isEmpty();
        assertThat(groups.get(1).has("settingsError")).isFalse();

        verify(evolution, org.mockito.Mockito.times(1)).setGroupDescription(anyString(), eq("602@g.us"), anyString());
        verify(evolution, never()).setGroupPicture(anyString(), anyString(), any());

        // Número desconectado: espera sem gastar tentativas
        jdbc.update("update whatsapp_instances set status = 'DISCONNECTED' where id = ?::uuid", instanceA);
        body.put("name", "Final");
        update(id, body);
        Instant later = Instant.now();
        for (int i = 0; i < 12; i++) {
            applier.tick(later.plusSeconds(61L * i));
        }
        assertThat(detail(id).at("/groups/0/pendingSettings").toString()).contains("NAME");
        jdbc.update("update whatsapp_instances set status = 'CONNECTED' where id = ?::uuid", instanceA);
        applier.tick(later.plusSeconds(3600));
        assertThat(detail(id).at("/groups/0/name").asText()).isEqualTo("#01 Final");
    }

    // ---- utilidades ----

    private JsonNode update(String id, Map<String, Object> body) throws Exception {
        return read(mvc.perform(auth(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/group-links/" + id)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isOk()));
    }

    private JsonNode detail(String id) throws Exception {
        return read(mvc.perform(auth(get("/api/v1/group-links/" + id))).andExpect(status().isOk()));
    }


    private void tick() {
        clock = clock.plusSeconds(60);
        rotator.tick(clock);
    }

    private Map<String, Object> link(String name) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", name);
        b.put("instanceId", instanceA);
        b.put("maxParticipants", 1000);
        b.put("prepareAt", 950);
        b.put("switchAt", 990);
        b.put("onlyAdmins", true);
        return b;
    }

    private String createOffer() throws Exception {
        return read(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("title", "Teclado", "promoPrice", "150.00",
                        "productUrl", "https://www.kabum.com.br/p/1", "status", "ACTIVE"))))
                .andExpect(status().isCreated())).get("id").asText();
    }

    private String createCampaign(String offerId, String linkId) throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", "Sequência");
        b.put("offerIds", List.of(offerId));
        b.put("linkIds", List.of(linkId));
        b.put("instanceIds", List.of(instanceA));
        b.put("messageBody", "{titulo} por {preco_promocional}");
        b.put("scheduleType", "RECURRING");
        b.put("repeatEveryMinutes", 60);
        b.put("intervalSeconds", 60);
        return read(mvc.perform(auth(post("/api/v1/campaigns")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(b))).andExpect(status().isCreated())).at("/summary/id").asText();
    }

    private List<String> groupNamesOf(String campaignId) throws Exception {
        List<String> names = new java.util.ArrayList<>();
        read(mvc.perform(auth(get("/api/v1/publications?size=100&campaignId=" + campaignId)))).get("items")
                .forEach(p -> names.add(p.get("groupName").asText()));
        return names;
    }

    private JsonNode groupByName(String name) throws Exception {
        for (JsonNode g : read(mvc.perform(auth(get("/api/v1/groups?size=100")))).get("items")) {
            if (g.get("name").asText().equals(name)) {
                return g;
            }
        }
        throw new AssertionError("grupo não encontrado: " + name);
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
