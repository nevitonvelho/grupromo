package com.grupix.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Extensão do navegador: login com e-mail e senha, token de escopo restrito e desconexão. */
@IntegrationTest
class ExtensionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    Account account;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Extensao");
    }

    @Test
    void loginIssuesScopedAccessThatOnlyReachesExtensionRoutes() throws Exception {
        String token = login(account.password()).get("token").asText();
        assertThat(token).startsWith("gpxe_");
        String access = access(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(account.email()))
                .andReturn().getResponse().getContentAsString();
        String bearer = "Bearer " + json.readTree(access).get("accessToken").asText();

        // Rotas da extensão
        mvc.perform(get("/api/v1/campaigns").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/offers").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/offers").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "Fone", "promoPrice", "99.90",
                                "productUrl", "https://www.amazon.com.br/dp/B0TESTE123?tag=meu-20"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.marketplace").value("AMAZON"));
        // Fora do escopo: grupos, números, usuários, campanhas (editar) e as próprias sessões
        // Consulta o produto na loja conectada, mas não vê nem altera as conexões
        mvc.perform(get("/api/v1/integrations/AMAZON/products").param("q", "https://www.amazon.com.br/dp/B0ABCDEFGH")
                .header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("store-not-connected"));
        mvc.perform(get("/api/v1/integrations").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
        // A única conexão que ela envia é o login do Mercado Livre (aqui falta uma oferta para o teste)
        String session = "{\"credentialId\":\"sessao\",\"secret\":\"ssid=abc\"}";
        mvc.perform(put("/api/v1/integrations/MERCADO_LIVRE").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON).content(session)).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("sample-offer-required"));
        mvc.perform(put("/api/v1/integrations/SHOPEE").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON).content(session)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/integrations/MERCADO_LIVRE").header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/integrations/AMAZON").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/groups").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/extension/sessions").header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/campaigns").header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());

        // O painel vê a extensão conectada e pode desconectá-la
        JsonNode sessions = json.readTree(mvc.perform(get("/api/v1/extension/sessions")
                .header(HttpHeaders.AUTHORIZATION, account.bearer())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(sessions).hasSize(1);
        assertThat(sessions.get(0).get("device").asText()).isEqualTo("Chrome · teste");
        mvc.perform(delete("/api/v1/extension/sessions/" + sessions.get(0).get("id").asText())
                .header(HttpHeaders.AUTHORIZATION, account.bearer())).andExpect(status().isNoContent());
        access(token).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("extension-session-expired"));
    }

    @Test
    void wrongPasswordLogoutAndPasswordChangeEndTheConnection() throws Exception {
        mvc.perform(post("/api/v1/extension/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", account.email(), "password", "errada123"))))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("invalid-credentials"));
        access("gpxe_inexistente").andExpect(status().isUnauthorized());

        String first = login(account.password()).get("token").asText();
        mvc.perform(post("/api/v1/extension/logout").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", first)))).andExpect(status().isNoContent());
        access(first).andExpect(status().isUnauthorized());

        String second = login(account.password()).get("token").asText();
        access(second).andExpect(status().isOk());
        mvc.perform(put("/api/v1/auth/password").header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", account.password(),
                                "newPassword", "OutraSenha456"))))
            .andExpect(status().is2xxSuccessful());
        access(second).andExpect(status().isUnauthorized());
    }

    @Test
    void extensionOriginPassesCors() throws Exception {
        mvc.perform(options("/api/v1/extension/login")
                        .header(HttpHeaders.ORIGIN, "chrome-extension://abcdefghijklmnopabcdefghijklmnop")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                    "chrome-extension://abcdefghijklmnopabcdefghijklmnop"));
        mvc.perform(options("/api/v1/extension/login")
                        .header(HttpHeaders.ORIGIN, "https://site-malicioso.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
            .andExpect(status().isForbidden());
    }

    private JsonNode login(String password) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/extension/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", account.email(), "password", password,
                                "device", "Chrome · teste"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions access(String token) throws Exception {
        return mvc.perform(post("/api/v1/extension/token").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token))));
    }
}
