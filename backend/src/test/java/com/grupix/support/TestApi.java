package com.grupix.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Atalhos para criar contas e obter tokens nos testes. */
public final class TestApi {

    public record Account(String email, String password, String accessToken, Cookie refreshCookie,
                          UUID userId, UUID tenantId) {

        public String bearer() {
            return "Bearer " + accessToken;
        }
    }

    private TestApi() {
    }

    public static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
    }

    public static Account register(MockMvc mvc, ObjectMapper json, String company) throws Exception {
        String email = uniqueEmail("admin");
        String password = "SenhaForte123";
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new java.util.LinkedHashMap<>(java.util.Map.of(
                                "companyName", company, "name", "Admin " + company,
                                "email", email, "password", password)))))
                .andExpect(status().isCreated())
                .andReturn();
        return toAccount(result, json, email, password);
    }

    public static Account login(MockMvc mvc, ObjectMapper json, String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return toAccount(result, json, email, password);
    }

    private static Account toAccount(MvcResult result, ObjectMapper json, String email, String password)
            throws Exception {
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        JsonNode tenant = body.path("user").path("tenant");
        return new Account(email, password, body.get("accessToken").asText(),
                result.getResponse().getCookie("grupix_rt"),
                UUID.fromString(body.path("user").path("id").asText()),
                tenant.isMissingNode() || tenant.isNull() ? null : UUID.fromString(tenant.path("id").asText()));
    }
}
