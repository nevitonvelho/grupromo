package com.grupix.tenant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/**
 * Prova que um cliente (tenant A) não consegue ler, alterar nem excluir dados de outro (tenant B),
 * mesmo conhecendo os IDs. Recursos de outro tenant respondem 404 (sem revelar que existem).
 */
@IntegrationTest
class TenantIsolationIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    Account tenantA;
    Account tenantB;
    String userOfB;
    String instanceOfB;

    @BeforeEach
    void setUp() throws Exception {
        tenantA = TestApi.register(mvc, json, "Tenant A");
        tenantB = TestApi.register(mvc, json, "Tenant B");

        userOfB = json.readTree(mvc.perform(post("/api/v1/users").header(HttpHeaders.AUTHORIZATION, tenantB.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Usuário B", "email", TestApi.uniqueEmail("b"),
                                "password", "SenhaForte123", "role", "TENANT_USER"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        instanceOfB = json.readTree(mvc.perform(post("/api/v1/whatsapp/instances")
                        .header(HttpHeaders.AUTHORIZATION, tenantB.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Número B"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    @Test
    void usersOfAnotherTenantAreInvisibleAndUntouchable() throws Exception {
        mvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, tenantA.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].email").value(tenantA.email()));

        mvc.perform(put("/api/v1/users/" + userOfB).header(HttpHeaders.AUTHORIZATION, tenantA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Invadido", "role", "TENANT_ADMIN", "status", "ACTIVE"))))
            .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/users/" + userOfB).header(HttpHeaders.AUTHORIZATION, tenantA.bearer()))
            .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/users/" + tenantB.userId()).header(HttpHeaders.AUTHORIZATION, tenantA.bearer()))
            .andExpect(status().isNotFound());
    }

    @Test
    void whatsappNumbersOfAnotherTenantAreInvisibleAndUntouchable() throws Exception {
        mvc.perform(get("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, tenantA.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        String base = "/api/v1/whatsapp/instances/" + instanceOfB;
        mvc.perform(get(base).header(HttpHeaders.AUTHORIZATION, tenantA.bearer())).andExpect(status().isNotFound());
        mvc.perform(post(base + "/connect").header(HttpHeaders.AUTHORIZATION, tenantA.bearer())).andExpect(status().isNotFound());
        mvc.perform(post(base + "/sync").header(HttpHeaders.AUTHORIZATION, tenantA.bearer())).andExpect(status().isNotFound());
        mvc.perform(post(base + "/disconnect").header(HttpHeaders.AUTHORIZATION, tenantA.bearer())).andExpect(status().isNotFound());
        mvc.perform(put(base).header(HttpHeaders.AUTHORIZATION, tenantA.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Invadido\"}"))
            .andExpect(status().isNotFound());
        mvc.perform(delete(base).header(HttpHeaders.AUTHORIZATION, tenantA.bearer())).andExpect(status().isNotFound());

        // O dono continua vendo o número intacto
        mvc.perform(get(base).header(HttpHeaders.AUTHORIZATION, tenantB.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Número B"));
    }

    @Test
    void tenantIdInRequestBodyIsIgnored() throws Exception {
        mvc.perform(post("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, tenantA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Tentativa", "tenantId", tenantB.tenantId().toString()))))
            .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/whatsapp/instances").header(HttpHeaders.AUTHORIZATION, tenantB.bearer()))
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].name").value("Número B"));
    }
}
