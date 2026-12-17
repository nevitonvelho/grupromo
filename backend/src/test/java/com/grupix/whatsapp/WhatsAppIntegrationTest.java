package com.grupix.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.integration.evolution.EvolutionModels.ConnectResult;
import com.grupix.integration.evolution.EvolutionModels.ConnectionState;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class WhatsAppIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EvolutionApiClient evolution;
    @Autowired JdbcTemplate jdbc;

    Account account;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Zap");
        when(evolution.webhookUrl(anyString())).thenAnswer(i -> "http://backend:8080/webhooks/evolution/" + i.getArgument(0));
    }

    @Test
    void createConnectAndReceiveWebhookUntilConnected() throws Exception {
        // 1. Adicionar número: cria instância e webhook autenticado na Evolution
        String body = mvc.perform(post("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Vendas\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Vendas"))
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.evolutionName").doesNotExist())
            .andExpect(jsonPath("$.webhookSecretHash").doesNotExist())
            .andReturn().getResponse().getContentAsString();
        String id = json.readTree(body).get("id").asText();
        String evolutionName = "gx-" + id.replace("-", "");

        verify(evolution).createInstance(evolutionName);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(evolution).setWebhook(eq(evolutionName), eq("http://backend:8080/webhooks/evolution/" + id), headers.capture());
        String secret = headers.getValue().get(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER);
        assertThat(secret).hasSizeGreaterThan(30);
        String storedHash = jdbc.queryForObject("select webhook_secret_hash from whatsapp_instances where id = ?::uuid",
                String.class, id);
        assertThat(storedHash).isNotEqualTo(secret).hasSize(64);

        // 2. Conectar: devolve o QR Code sem cache
        when(evolution.connect(evolutionName))
            .thenReturn(new ConnectResult("data:image/png;base64,AAAA", null, ConnectionState.CONNECTING));
        mvc.perform(post("/api/v1/whatsapp/instances/" + id + "/connect").header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.status").value("CONNECTING"))
            .andExpect(jsonPath("$.qrCode").value("data:image/png;base64,AAAA"));

        // 3. Webhook sem segredo ou com segredo errado é rejeitado
        String openEvent = json.writeValueAsString(Map.of("event", "connection.update", "instance", evolutionName,
                "data", Map.of("instance", evolutionName, "state", "open", "statusReason", 200,
                        "wuid", "5511999998888@s.whatsapp.net", "profileName", "Loja Zap")));
        mvc.perform(post("/webhooks/evolution/" + id).contentType(MediaType.APPLICATION_JSON).content(openEvent))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, "errado")
                        .contentType(MediaType.APPLICATION_JSON).content(openEvent))
            .andExpect(status().isUnauthorized());

        // 4. Webhook válido conecta; entrega duplicada é ignorada
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON).content(openEvent))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result").value("processed"));
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON).content(openEvent))
            .andExpect(jsonPath("$.result").value("duplicate"));

        mvc.perform(get("/api/v1/whatsapp/instances/" + id).header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(jsonPath("$.status").value("CONNECTED"))
            .andExpect(jsonPath("$.phoneNumber").value("5511999998888"))
            .andExpect(jsonPath("$.profileName").value("Loja Zap"));

        // 5. Payload de outra instância com o segredo desta é recusado
        String foreign = openEvent.replace(evolutionName, "gx-outra");
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON).content(foreign))
            .andExpect(status().isBadRequest());

        // 6. Desconectar e excluir
        mvc.perform(post("/api/v1/whatsapp/instances/" + id + "/disconnect").header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(jsonPath("$.status").value("DISCONNECTED"));
        verify(evolution).logout(evolutionName);
        mvc.perform(delete("/api/v1/whatsapp/instances/" + id).header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(status().isNoContent());
        verify(evolution).deleteInstance(evolutionName);
    }

    @Test
    void restrictionByWhatsappPausesNumberAndIsAudited() throws Exception {
        String id = createInstance("Restrito");
        String evolutionName = "gx-" + id.replace("-", "");
        String secret = capturedSecret(evolutionName);
        sendWebhook(id, secret, Map.of("event", "connection.update", "instance", evolutionName,
                "data", Map.of("state", "open", "wuid", "5511911112222@s.whatsapp.net")));

        sendWebhook(id, secret, Map.of("event", "connection.update", "instance", evolutionName,
                "data", Map.of("state", "close", "statusReason", 403)));

        mvc.perform(get("/api/v1/whatsapp/instances/" + id).header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(jsonPath("$.status").value("RESTRICTED"))
            .andExpect(jsonPath("$.statusReason").value("O WhatsApp restringiu este número. As publicações dele foram pausadas."));
        Integer audits = jdbc.queryForObject("""
                select count(*) from audit_logs where entity_id = ?::uuid and action = 'WHATSAPP_STATUS_CHANGED'
                and details->>'to' = 'RESTRICTED'""", Integer.class, id);
        assertThat(audits).isEqualTo(1);
    }

    @Test
    void transientCloseDuringQrPairingDoesNotMarkDisconnected() throws Exception {
        String id = createInstance("Pareando");
        String evolutionName = "gx-" + id.replace("-", "");
        String secret = capturedSecret(evolutionName);
        when(evolution.connect(evolutionName))
            .thenReturn(new ConnectResult("data:image/png;base64,QR", null, ConnectionState.CONNECTING));
        mvc.perform(post("/api/v1/whatsapp/instances/" + id + "/connect").header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(status().isOk());

        // 515 = "restart required", enviado logo após a leitura do QR Code
        sendWebhook(id, secret, Map.of("event", "connection.update", "instance", evolutionName,
                "data", Map.of("state", "close", "statusReason", 515)));
        mvc.perform(get("/api/v1/whatsapp/instances/" + id).header(HttpHeaders.AUTHORIZATION, account.bearer()))
            .andExpect(jsonPath("$.status").value("CONNECTING"));
    }

    @Test
    void evolutionFailureOnCreateDoesNotLeaveRecords() throws Exception {
        doThrow(new EvolutionException(0, "down")).when(evolution).createInstance(anyString());
        mvc.perform(post("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Falha\"}"))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("whatsapp-unavailable"));
        Integer count = jdbc.queryForObject("select count(*) from whatsapp_instances where tenant_id = ?",
                Integer.class, account.tenantId());
        assertThat(count).isZero();
    }

    /** Regressão: a Evolution dispara webhooks de desconexão durante a exclusão do número. */
    @Test
    void webhookArrivingDuringDeletionIsHandledWithoutError() throws Exception {
        String id = createInstance("Corrida");
        String evolutionName = "gx-" + id.replace("-", "");
        String secret = capturedSecret(evolutionName);
        java.util.concurrent.CountDownLatch inLogout = new java.util.concurrent.CountDownLatch(1);
        org.mockito.Mockito.doAnswer(inv -> {
            inLogout.countDown();
            Thread.sleep(1500); // a exclusão segura a linha enquanto o webhook chega
            return null;
        }).when(evolution).logout(evolutionName);

        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        var deletion = executor.submit(() -> mvc.perform(delete("/api/v1/whatsapp/instances/" + id)
                .header(HttpHeaders.AUTHORIZATION, account.bearer())).andReturn().getResponse().getStatus());
        assertThat(inLogout.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        int webhookStatus = mvc.perform(post("/webhooks/evolution/" + id)
                        .header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("event", "connection.update", "instance", evolutionName,
                                "data", Map.of("state", "open")))))
                .andReturn().getResponse().getStatus();

        assertThat(deletion.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(204);
        assertThat(webhookStatus).isIn(200, 401);
        executor.shutdown();
    }

    @Test
    void duplicateNameIsRejected() throws Exception {
        createInstance("Principal");
        mvc.perform(post("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"principal\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void webhookForUnknownInstanceIsRejected() throws Exception {
        mvc.perform(post("/webhooks/evolution/" + UUID.randomUUID())
                        .header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, "x")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
    }

    private String createInstance(String name) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/whatsapp/instances")
                        .header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private String capturedSecret(String evolutionName) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(evolution).setWebhook(eq(evolutionName), anyString(), headers.capture());
        return headers.getValue().get(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER);
    }

    private void sendWebhook(String id, String secret, Map<String, Object> event) throws Exception {
        mvc.perform(post("/webhooks/evolution/" + id).header(WhatsAppInstanceService.WEBHOOK_SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(event)))
            .andExpect(status().isOk());
    }
}
