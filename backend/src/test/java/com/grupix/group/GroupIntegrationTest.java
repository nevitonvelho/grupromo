package com.grupix.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.GroupInfo;
import com.grupix.integration.evolution.EvolutionModels.GroupRole;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import com.grupix.whatsapp.WhatsAppInstanceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class GroupIntegrationTest {

    static final String PHONE = "5511988887777";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EvolutionApiClient evolution;
    @Autowired JdbcTemplate jdbc;

    Account account;
    String instanceId;
    String evolutionName;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Grupos");
        when(evolution.webhookUrl(anyString())).thenAnswer(i -> "http://backend:8080/webhooks/evolution/" + i.getArgument(0));
        instanceId = createInstance(account, "Vendas");
        evolutionName = "gx-" + instanceId.replace("-", "");
        markConnected(instanceId, PHONE);
    }

    @Test
    void syncListsGroupsWithAvailabilityAndPreservesPreferencesOnResync() throws Exception {
        when(evolution.fetchGroups(evolutionName)).thenReturn(List.of(
                group("1@g.us", "Promoções Abertas", 120, false, Map.of()),
                group("2@g.us", "Avisos Oficiais", 800, true, Map.of()),
                group("3@g.us", "Equipe Admin", 5, true, Map.of(PHONE, GroupRole.ADMIN))));

        mvc.perform(auth(post("/api/v1/groups/sync")))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.instances[0].syncStatus").value("DONE"))
            .andExpect(jsonPath("$.totalGroups").value(3));

        JsonNode page = list("");
        assertThat(page.get("total").asInt()).isEqualTo(3);
        assertThat(names(page)).containsExactly("Avisos Oficiais", "Equipe Admin", "Promoções Abertas");
        JsonNode avisos = byName(page, "Avisos Oficiais");
        assertThat(avisos.get("availability").asText()).isEqualTo("ADMINS_ONLY");
        assertThat(avisos.get("active").asBoolean()).isFalse();
        assertThat(avisos.get("participantsCount").asInt()).isEqualTo(800);
        assertThat(avisos.get("senders").get(0).get("instanceName").asText()).isEqualTo("Vendas");
        assertThat(avisos.get("senders").get(0).get("canSend").asBoolean()).isFalse();
        assertThat(byName(page, "Equipe Admin").get("availability").asText()).isEqualTo("AVAILABLE");
        assertThat(byName(page, "Equipe Admin").get("senders").get(0).get("role").asText()).isEqualTo("ADMIN");
        String promoId = byName(page, "Promoções Abertas").get("id").asText();
        String avisosId = avisos.get("id").asText();

        // Ativar um grupo em que nenhum número pode publicar é recusado
        mvc.perform(auth(patch("/api/v1/groups/" + avisosId)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("group-not-sendable"));
        mvc.perform(auth(patch("/api/v1/groups/" + promoId)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true,\"favorite\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(true))
            .andExpect(jsonPath("$.favorite").value(true));

        // Favoritos primeiro; filtros e busca
        assertThat(names(list("")).getFirst()).isEqualTo("Promoções Abertas");
        assertThat(names(list("&active=true"))).containsExactly("Promoções Abertas");
        assertThat(names(list("&search=avisos"))).containsExactly("Avisos Oficiais");
        assertThat(names(list("&search=3@g"))).containsExactly("Equipe Admin");
        assertThat(names(list("&search=%25"))).isEmpty(); // curinga é tratado como texto

        // Nova sincronização: o número saiu de "Promoções" e o grupo de avisos mudou de nome
        when(evolution.fetchGroups(evolutionName)).thenReturn(List.of(
                group("2@g.us", "Avisos (novo nome)", 801, true, Map.of()),
                group("3@g.us", "Equipe Admin", 5, true, Map.of(PHONE, GroupRole.ADMIN))));
        mvc.perform(auth(post("/api/v1/groups/sync?instanceId=" + instanceId))).andExpect(status().isAccepted());

        JsonNode after = list("");
        assertThat(after.get("total").asInt()).isEqualTo(3);
        JsonNode promo = byName(after, "Promoções Abertas");
        assertThat(promo.get("availability").asText()).isEqualTo("UNAVAILABLE");
        assertThat(promo.get("active").asBoolean()).isTrue();   // preferência do cliente preservada
        assertThat(promo.get("favorite").asBoolean()).isTrue();
        assertThat(promo.get("senders").get(0).get("status").asText()).isEqualTo("REMOVED");
        assertThat(byName(after, "Avisos (novo nome)").get("participantsCount").asInt()).isEqualTo(801);
        assertThat(names(list("&instanceId=" + instanceId))).containsExactly("Avisos (novo nome)", "Equipe Admin");
    }

    @Test
    void bulkActivationSkipsGroupsWhereNoNumberCanPublish() throws Exception {
        when(evolution.fetchGroups(evolutionName)).thenReturn(List.of(
                group("1@g.us", "A", 10, false, Map.of()),
                group("2@g.us", "B", 10, true, Map.of())));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        JsonNode page = list("");
        String ids = json.writeValueAsString(List.of(page.get("items").get(0).get("id").asText(),
                page.get("items").get(1).get("id").asText()));

        mvc.perform(auth(patch("/api/v1/groups")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":" + ids + ",\"active\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.updated").value(1))
            .andExpect(jsonPath("$.skipped").value(1));
        assertThat(names(list("&active=true"))).containsExactly("A");
    }

    @Test
    void secondNumberInSameGroupBecomesAlternativeSender() throws Exception {
        when(evolution.fetchGroups(evolutionName)).thenReturn(List.of(group("1@g.us", "Comum", 10, false, Map.of())));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());

        String second = createInstance(account, "Reserva");
        markConnected(second, "5511977776666");
        when(evolution.fetchGroups("gx-" + second.replace("-", "")))
            .thenReturn(List.of(group("1@g.us", "Comum", 10, false, Map.of())));
        mvc.perform(auth(post("/api/v1/groups/sync?instanceId=" + second))).andExpect(status().isAccepted());

        JsonNode senders = list("").get("items").get(0).get("senders");
        assertThat(senders).hasSize(2);
        assertThat(senders.get(0).get("instanceName").asText()).isEqualTo("Vendas");
        assertThat(senders.get(0).get("priority").asInt()).isEqualTo(1);
        assertThat(senders.get(1).get("instanceName").asText()).isEqualTo("Reserva");
        assertThat(senders.get(1).get("priority").asInt()).isEqualTo(2);
    }

    @Test
    void groupsOfAnotherCompanyAreInvisible() throws Exception {
        when(evolution.fetchGroups(evolutionName)).thenReturn(List.of(group("1@g.us", "Privado", 10, false, Map.of())));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        String groupId = list("").get("items").get(0).get("id").asText();

        Account other = TestApi.register(mvc, json, "Concorrente");
        mvc.perform(get("/api/v1/groups").header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/groups?instanceId=" + instanceId).header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(jsonPath("$.total").value(0));
        mvc.perform(patch("/api/v1/groups/" + groupId).header(HttpHeaders.AUTHORIZATION, other.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"favorite\":true}"))
            .andExpect(status().isNotFound());
        mvc.perform(patch("/api/v1/groups").header(HttpHeaders.AUTHORIZATION, other.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + groupId + "\"],\"favorite\":true}"))
            .andExpect(jsonPath("$.updated").value(0));
        mvc.perform(post("/api/v1/groups/sync?instanceId=" + instanceId).header(HttpHeaders.AUTHORIZATION, other.bearer()))
            .andExpect(status().isNotFound());
        assertThat(list("").get("items").get(0).get("favorite").asBoolean()).isFalse();
    }

    @Test
    void syncRequiresConnectedNumberAndReportsEvolutionFailure() throws Exception {
        Account fresh = TestApi.register(mvc, json, "Sem Numero");
        mvc.perform(post("/api/v1/groups/sync").header(HttpHeaders.AUTHORIZATION, fresh.bearer()))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("no-connected-instance"));

        when(evolution.fetchGroups(evolutionName)).thenThrow(new EvolutionException(500, "fetchAllGroups falhou"));
        mvc.perform(auth(post("/api/v1/groups/sync"))).andExpect(status().isAccepted());
        mvc.perform(auth(get("/api/v1/groups/sync")))
            .andExpect(jsonPath("$.instances[0].syncStatus").value("FAILED"))
            .andExpect(jsonPath("$.instances[0].syncError").isNotEmpty());
    }

    @Test
    void connectingNumberTriggersSyncAndGroupWebhooksUpdateList() throws Exception {
        Account other = TestApi.register(mvc, json, "Webhook");
        String id = createInstance(other, "Novo");
        String name = "gx-" + id.replace("-", "");
        String secret = capturedSecret(name);
        when(evolution.fetchGroups(name)).thenReturn(List.of(group("9@g.us", "Inicial", 3, false, Map.of())));

        webhook(id, secret, Map.of("event", "connection.update", "instance", name,
                "data", Map.of("state", "open", "wuid", "5511966665555@s.whatsapp.net")));
        verify(evolution).fetchGroups(name);

        // Entrou em um grupo novo (só admins enviam, e o número é admin)
        webhook(id, secret, Map.of("event", "groups.upsert", "instance", name, "data", List.of(Map.of(
                "id", "10@g.us", "subject", "Recém-criado", "size", 2, "announce", true,
                "participants", List.of(Map.of("id", "1@lid", "phoneNumber", "5511966665555@s.whatsapp.net",
                        "admin", "superadmin"))))));
        // Grupo existente renomeado
        webhook(id, secret, Map.of("event", "group.update", "instance", name,
                "data", List.of(Map.of("id", "9@g.us", "subject", "Renomeado"))));
        // Atualização de grupo desconhecido não cria registro
        webhook(id, secret, Map.of("event", "group.update", "instance", name,
                "data", Map.of("id", "77@g.us", "subject", "Fantasma")));

        JsonNode page = json.readTree(mvc.perform(get("/api/v1/groups").header(HttpHeaders.AUTHORIZATION, other.bearer()))
                .andReturn().getResponse().getContentAsString());
        assertThat(names(page)).containsExactly("Recém-criado", "Renomeado");
        assertThat(byName(page, "Recém-criado").get("availability").asText()).isEqualTo("AVAILABLE");
    }

    // ---------------------------------------------------------------------------------------

    private static GroupInfo group(String jid, String subject, int size, boolean announce, Map<String, GroupRole> admins) {
        return new GroupInfo(jid, subject, size, announce, admins);
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header(HttpHeaders.AUTHORIZATION, account.bearer());
    }

    private JsonNode list(String query) throws Exception {
        return json.readTree(mvc.perform(auth(get("/api/v1/groups?size=100" + query)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static List<String> names(JsonNode page) {
        List<String> names = new java.util.ArrayList<>();
        page.get("items").forEach(i -> names.add(i.get("name").asText()));
        return names;
    }

    private static JsonNode byName(JsonNode page, String name) {
        for (JsonNode item : page.get("items")) {
            if (item.get("name").asText().equals(name)) {
                return item;
            }
        }
        throw new AssertionError("Grupo não encontrado: " + name);
    }

    private String createInstance(Account owner, String name) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/whatsapp/instances")
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private void markConnected(String id, String phone) {
        jdbc.update("update whatsapp_instances set status = 'CONNECTED', phone_number = ? where id = ?::uuid", phone, id);
    }

    private String capturedSecret(String name) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(evolution).setWebhook(org.mockito.ArgumentMatchers.eq(name), anyString(), headers.capture());
        return headers.getValue().get(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER);
    }

    private void webhook(String id, String secret, Map<String, Object> event) throws Exception {
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(event)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result").value("processed"));
    }
}
