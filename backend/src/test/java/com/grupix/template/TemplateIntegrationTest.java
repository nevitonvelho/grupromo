package com.grupix.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class TemplateIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    Account account;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Modelos");
    }

    @Test
    void companyStartsWithDefaultTemplateAndCanManageOthers() throws Exception {
        JsonNode list = read(get("/api/v1/templates"));
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("name").asText()).isEqualTo("Padrão");
        assertThat(list.get(0).get("isDefault").asBoolean()).isTrue();
        String defaultId = list.get(0).get("id").asText();
        assertThat(read(get("/api/v1/templates"))).hasSize(1); // não duplica

        JsonNode curto = json.readTree(mvc.perform(auth(post("/api/v1/templates")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Curto", "body", "{titulo} por R$ {preco_promocional}\n{link}"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String curtoId = curto.get("id").asText();
        assertThat(curto.get("isDefault").asBoolean()).isFalse();

        mvc.perform(auth(post("/api/v1/templates")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Errado", "body", "{titulo} {preco}"))))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("unknown-variable"))
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("{preco}")));
        mvc.perform(auth(post("/api/v1/templates")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "curto", "body", "{titulo}"))))
            .andExpect(status().isConflict());

        mvc.perform(auth(delete("/api/v1/templates/" + defaultId)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("default-template"));
        mvc.perform(auth(post("/api/v1/templates/" + curtoId + "/default"))).andExpect(jsonPath("$.isDefault").value(true));
        JsonNode after = read(get("/api/v1/templates"));
        assertThat(after.get(0).get("name").asText()).isEqualTo("Curto");
        assertThat(after.get(1).get("isDefault").asBoolean()).isFalse();
        mvc.perform(auth(delete("/api/v1/templates/" + defaultId))).andExpect(status().isNoContent());

        mvc.perform(auth(put("/api/v1/templates/" + curtoId)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Curto", "body", "*{titulo}*"))))
            .andExpect(jsonPath("$.body").value("*{titulo}*"));
    }

    @Test
    void previewUsesSavedOfferDraftOrSample() throws Exception {
        String offerId = json.readTree(mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "Air Fryer", "productUrl", "https://loja.com/af",
                                "promoPrice", 349.9))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        // Oferta salva sem preço original, sem cupom e sem imagem: linhas sem valor somem
        JsonNode saved = preview(Map.of("offerId", offerId));
        assertThat(saved.get("text").asText())
            .contains("*Air Fryer*", "Por *R$ 349,90*", "https://loja.com/af")
            .doesNotContain("De ~R$", "Cupom", "desconto");
        assertThat(saved.get("hasImage").asBoolean()).isFalse();
        assertThat(saved.get("limit").asInt()).isEqualTo(4096);

        // Rascunho do formulário com texto em edição
        JsonNode draft = preview(Map.of("body", "{titulo} — {desconto}% OFF {xyz}", "offer", Map.of(
                "title", "TV", "originalPrice", 2000, "promoPrice", 1500, "productUrl", "https://a.com/tv", "hasImage", true)));
        assertThat(draft.get("text").asText()).isEqualTo("TV — 25% OFF {xyz}");
        assertThat(draft.get("unknownVariables").get(0).asText()).isEqualTo("xyz");
        assertThat(draft.get("limit").asInt()).isEqualTo(1024);

        // Sem oferta: exemplo
        assertThat(preview(Map.of()).get("text").asText()).contains("Fone de Ouvido");

        // Texto acima do limite de legenda é sinalizado
        JsonNode longo = preview(Map.of("body", "x".repeat(1100), "offer", Map.of("title", "A", "promoPrice", 1,
                "productUrl", "https://a.com", "hasImage", true)));
        assertThat(longo.get("exceedsLimit").asBoolean()).isTrue();
    }

    private JsonNode preview(Map<String, Object> body) throws Exception {
        return json.readTree(mvc.perform(auth(post("/api/v1/templates/preview")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(auth(request)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header(HttpHeaders.AUTHORIZATION, account.bearer());
    }
}
