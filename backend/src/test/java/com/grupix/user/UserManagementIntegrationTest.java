package com.grupix.user;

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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class UserManagementIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void adminManagesUsersAndOperatorCannot() throws Exception {
        Account admin = TestApi.register(mvc, json, "Equipe");
        String operatorEmail = TestApi.uniqueEmail("operador");

        String created = mvc.perform(post("/api/v1/users").header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Operador", "email", operatorEmail,
                                "password", "SenhaOperador1", "role", "TENANT_USER"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("TENANT_USER"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andReturn().getResponse().getContentAsString();
        String operatorId = json.readTree(created).get("id").asText();

        mvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, admin.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));

        Account operator = TestApi.login(mvc, json, operatorEmail, "SenhaOperador1");
        mvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, operator.bearer()))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/users").header(HttpHeaders.AUTHORIZATION, operator.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "X", "email", TestApi.uniqueEmail("x"),
                                "password", "SenhaOperador1", "role", "TENANT_ADMIN"))))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/settings").header(HttpHeaders.AUTHORIZATION, operator.bearer()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.imageFormat").value("SQUARE_FIT"));
        mvc.perform(put("/api/v1/settings").header(HttpHeaders.AUTHORIZATION, operator.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"imageFormat\":\"ORIGINAL\"}"))
            .andExpect(status().isForbidden());

        // Desativar encerra as sessões do usuário imediatamente
        mvc.perform(put("/api/v1/users/" + operatorId).header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Operador", "role", "TENANT_USER",
                                "status", "DISABLED"))))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/refresh").cookie(operator.refreshCookie())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", operatorEmail, "password", "SenhaOperador1"))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("user-disabled"));

        mvc.perform(delete("/api/v1/users/" + operatorId).header(HttpHeaders.AUTHORIZATION, admin.bearer()))
            .andExpect(status().isNoContent());
    }

    @Test
    void cannotCreateSuperAdminNorRemoveLastAdmin() throws Exception {
        Account admin = TestApi.register(mvc, json, "Regras");
        mvc.perform(post("/api/v1/users").header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "X", "email", TestApi.uniqueEmail("x"),
                                "password", "SenhaForte123", "role", "SUPER_ADMIN"))))
            .andExpect(status().isBadRequest());

        mvc.perform(put("/api/v1/users/" + admin.userId()).header(HttpHeaders.AUTHORIZATION, admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Eu", "role", "TENANT_USER", "status", "ACTIVE"))))
            .andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/users/" + admin.userId()).header(HttpHeaders.AUTHORIZATION, admin.bearer()))
            .andExpect(status().isConflict());
    }

    @Test
    void profileCanBeUpdated() throws Exception {
        Account a = TestApi.register(mvc, json, "Perfil");
        mvc.perform(put("/api/v1/me").header(HttpHeaders.AUTHORIZATION, a.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Novo Nome"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Novo Nome"));
    }
}
