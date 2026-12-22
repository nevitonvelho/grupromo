package com.grupix.offer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Conferência de preços pela extensão: vínculo com o produto, fila de conferência, atualização e esgotado. */
@IntegrationTest
class OfferPriceCheckIntegrationTest {

    static final String KEY = "AMAZON:B0ABCDEFGH";
    static final String PAGE = "https://www.amazon.com.br/dp/B0ABCDEFGH";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    Account account;
    String bearer; // token da extensão (escopo restrito)

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Precos");
        JsonNode login = read(mvc.perform(post("/api/v1/extension/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", account.email(), "password", account.password())))));
        JsonNode access = read(mvc.perform(post("/api/v1/extension/token").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", login.get("token").asText())))));
        bearer = "Bearer " + access.get("accessToken").asText();
    }

    @Test
    void extensionLinksChecksAndDeactivatesOffers() throws Exception {
        // Criada pela extensão com o produto de origem: já nasce conferida
        Map<String, Object> body = offer("Fone", "99.90", "199.90");
        body.put("sourceKey", KEY);
        body.put("sourceUrl", PAGE);
        JsonNode created = read(mvc.perform(ext(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()));
        String id = created.get("id").asText();
        assertThat(created.get("sourceKey").asText()).isEqualTo(KEY);
        assertThat(created.hasNonNull("priceCheckedAt")).isTrue();

        // Oferta manual (sem produto) não entra na fila; a vinculada entra quando fica antiga
        String manual = read(mvc.perform(ext(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer("Manual", "10.00", null))))).get("id").asText();
        assertThat(read(mvc.perform(ext(get("/api/v1/offers/price-check?olderThanHours=24"))))).isEmpty();
        jdbc.update("update offers set price_checked_at = now() - interval '30 hours' where id = ?::uuid", id);
        JsonNode due = read(mvc.perform(ext(get("/api/v1/offers/price-check?olderThanHours=24"))));
        assertThat(due).hasSize(1);
        assertThat(due.get(0).get("sourceUrl").asText()).isEqualTo(PAGE);
        assertThat(read(mvc.perform(ext(get("/api/v1/offers/by-source?key=" + KEY)))).get(0).get("id").asText())
                .isEqualTo(id);

        // Preço novo: "de" menor que o atual é descartado; a oferta sai da fila
        JsonNode checked = check(id, Map.of("promoPrice", "89.90", "originalPrice", "79.90"));
        assertThat(checked.get("changed").asBoolean()).isTrue();
        assertThat(checked.at("/offer/promoPrice").decimalValue()).isEqualByComparingTo("89.90");
        assertThat(checked.at("/offer/originalPrice").isMissingNode() || checked.at("/offer/originalPrice").isNull()).isTrue();
        assertThat(read(mvc.perform(ext(get("/api/v1/offers/price-check?olderThanHours=24"))))).isEmpty();
        assertThat(check(id, Map.of("promoPrice", "89.90")).get("changed").asBoolean()).isFalse();

        // Esgotado: desativa; voltar só com reactivate
        JsonNode out = check(id, Map.of("available", false));
        assertThat(out.get("deactivated").asBoolean()).isTrue();
        assertThat(out.at("/offer/status").asText()).isEqualTo("INACTIVE");
        assertThat(check(id, Map.of("promoPrice", "95.00")).at("/offer/status").asText()).isEqualTo("INACTIVE");
        assertThat(check(id, Map.of("promoPrice", "95.00", "reactivate", true)).at("/offer/status").asText())
                .isEqualTo("ACTIVE");

        // Oferta manual vinculada ao conferir; editar pelo painel não apaga o vínculo
        Map<String, Object> link = new HashMap<>(Map.of("promoPrice", "9.90"));
        link.put("sourceKey", "MERCADO_LIVRE:MLB123456789");
        link.put("sourceUrl", "https://produto.mercadolivre.com.br/MLB-123456789-cabo");
        assertThat(check(manual, link).at("/offer/sourceKey").asText()).isEqualTo("MERCADO_LIVRE:MLB123456789");
        mvc.perform(put("/api/v1/offers/" + manual).header(HttpHeaders.AUTHORIZATION, account.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(offer("Manual 2", "9.90", null))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sourceKey").value("MERCADO_LIVRE:MLB123456789"));
    }

    @Test
    void rejectsSourceFromAnotherSite() throws Exception {
        Map<String, Object> body = offer("Fone", "99.90", null);
        body.put("sourceKey", KEY);
        body.put("sourceUrl", "https://amazon.com.br.golpe.com/dp/B0ABCDEFGH");
        mvc.perform(ext(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("invalid-source"));
        body.put("sourceUrl", PAGE);
        body.put("sourceKey", "AMAZON:../../x");
        mvc.perform(ext(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isUnprocessableEntity());
    }

    private Map<String, Object> offer(String title, String promo, String original) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("title", title);
        b.put("promoPrice", promo);
        if (original != null) {
            b.put("originalPrice", original);
        }
        b.put("productUrl", "https://www.amazon.com.br/dp/B0ABCDEFGH?tag=meu-20");
        return b;
    }

    private JsonNode check(String id, Map<String, Object> body) throws Exception {
        return read(mvc.perform(ext(post("/api/v1/offers/" + id + "/price")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isOk()));
    }

    private MockHttpServletRequestBuilder ext(MockHttpServletRequestBuilder b) {
        return b.header(HttpHeaders.AUTHORIZATION, bearer);
    }

    private JsonNode read(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
