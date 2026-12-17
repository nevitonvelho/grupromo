package com.grupix.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.shared.mail.MailService;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@IntegrationTest
class AuthIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MailService mailService;
    @Autowired JdbcTemplate jdbc;

    @Test
    void registerCreatesTenantAdminAndHttpOnlyRefreshCookie() throws Exception {
        String email = TestApi.uniqueEmail("novo");
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("companyName", "Loja X", "name", "Ana",
                                "email", email.toUpperCase(), "password", "SenhaForte123"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.user.email").value(email))
            .andExpect(jsonPath("$.user.role").value("TENANT_ADMIN"))
            .andExpect(jsonPath("$.user.tenant.name").value("Loja X"))
            .andExpect(jsonPath("$.refreshToken").doesNotExist())
            .andExpect(cookie().httpOnly("grupix_rt", true))
            .andExpect(cookie().path("grupix_rt", "/api/v1/auth"))
            .andExpect(cookie().sameSite("grupix_rt", "Strict"));

        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
        assertThat(hash).startsWith("$2").doesNotContain("SenhaForte123");
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitive() throws Exception {
        Account a = TestApi.register(mvc, json, "Dup");
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("companyName", "Outra", "name", "B",
                                "email", a.email().toUpperCase(), "password", "SenhaForte123"))))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("email-in-use"));
    }

    @Test
    void registerValidatesInput() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("companyName", "", "name", "B",
                                "email", "nao-e-email", "password", "123"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.email").exists())
            .andExpect(jsonPath("$.errors.password").exists())
            .andExpect(jsonPath("$.errors.companyName").exists());
    }

    @Test
    void loginWithWrongPasswordOrUnknownEmailGivesSameError() throws Exception {
        Account a = TestApi.register(mvc, json, "Login");
        for (String[] creds : new String[][] {{a.email(), "errada123"}, {"ninguem@exemplo.com", "errada123"}}) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("email", creds[0], "password", creds[1]))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("E-mail ou senha inválidos."));
        }
        TestApi.login(mvc, json, a.email(), a.password());
    }

    @Test
    void meRequiresValidToken() throws Exception {
        Account a = TestApi.register(mvc, json, "Me");
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, a.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(a.email()));
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer forjado.token.aqui"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesTokenAndDetectsReuse() throws Exception {
        Account a = TestApi.register(mvc, json, "Refresh");
        Cookie original = a.refreshCookie();

        MvcResult rotated = mvc.perform(post("/api/v1/auth/refresh").cookie(original))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andReturn();
        Cookie second = rotated.getResponse().getCookie("grupix_rt");
        assertThat(second.getValue()).isNotEqualTo(original.getValue());

        // Reapresentar o token antigo (dentro da janela de tolerância) é recusado sem derrubar a sessão nova
        mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isUnauthorized());
        MvcResult third = mvc.perform(post("/api/v1/auth/refresh").cookie(second))
            .andExpect(status().isOk()).andReturn();

        // Fora da janela de tolerância, o reuso revoga a família inteira (suspeita de roubo)
        jdbc.update("update refresh_tokens set revoked_at = now() - interval '5 minutes' where token_hash = encode(sha256(?::bytea), 'hex')",
                original.getValue());
        mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(third.getResponse().getCookie("grupix_rt")))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesSessionAndClearsCookie() throws Exception {
        Account a = TestApi.register(mvc, json, "Logout");
        mvc.perform(post("/api/v1/auth/logout").cookie(a.refreshCookie()))
            .andExpect(status().isNoContent())
            .andExpect(cookie().maxAge("grupix_rt", 0));
        mvc.perform(post("/api/v1/auth/refresh").cookie(a.refreshCookie())).andExpect(status().isUnauthorized());
    }

    @Test
    void forgotAndResetPasswordFlow() throws Exception {
        Account a = TestApi.register(mvc, json, "Reset");

        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", a.email()))))
            .andExpect(status().isAccepted());
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mailService).send(eq(a.email()), anyString(), body.capture());
        Matcher m = Pattern.compile("redefinir-senha\\?token=([A-Za-z0-9_-]+)").matcher(body.getValue());
        assertThat(m.find()).isTrue();
        assertThat(body.getValue()).startsWith("Olá").contains("https://app.grupix.test/redefinir-senha");
        String token = m.group(1);

        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("token", token, "newPassword", "NovaSenha456"))))
            .andExpect(status().isNoContent());

        // Link de uso único; sessões antigas encerradas; nova senha funciona
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("token", token, "newPassword", "OutraSenha789"))))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/refresh").cookie(a.refreshCookie())).andExpect(status().isUnauthorized());
        TestApi.login(mvc, json, a.email(), "NovaSenha456");
    }

    @Test
    void forgotPasswordForUnknownEmailLooksTheSameAndSendsNothing() throws Exception {
        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "inexistente@exemplo.com"))))
            .andExpect(status().isAccepted());
        verify(mailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void changePasswordKeepsCurrentSessionAndEndsOthers() throws Exception {
        Account a = TestApi.register(mvc, json, "Troca");
        Account otherDevice = TestApi.login(mvc, json, a.email(), a.password());

        mvc.perform(put("/api/v1/auth/password").header(HttpHeaders.AUTHORIZATION, a.bearer()).cookie(a.refreshCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", "errada", "newPassword", "NovaSenha456"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("wrong-password"));

        mvc.perform(put("/api/v1/auth/password").header(HttpHeaders.AUTHORIZATION, a.bearer()).cookie(a.refreshCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", a.password(), "newPassword", "NovaSenha456"))))
            .andExpect(status().isNoContent());

        mvc.perform(post("/api/v1/auth/refresh").cookie(a.refreshCookie())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/refresh").cookie(otherDevice.refreshCookie())).andExpect(status().isUnauthorized());
    }

    @Test
    void suspendedTenantCannotSignIn() throws Exception {
        Account a = TestApi.register(mvc, json, "Suspensa");
        jdbc.update("update tenants set status = 'SUSPENDED' where id = ?", a.tenantId());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", a.email(), "password", a.password()))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("tenant-suspended"));
        mvc.perform(post("/api/v1/auth/refresh").cookie(a.refreshCookie())).andExpect(status().isForbidden());
    }
}
