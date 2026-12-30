package com.grupix.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.store.StoreException.Reason;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class StoreIntegrationIntegrationTest {

    static final String BASE = "/api/v1/integrations";
    static final String KEY = "AMAZON:B0ABCDEFGH";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AmazonCreatorsClient amazon;
    @Autowired ShopeeAffiliateClient shopee;
    @Autowired MercadoLivreClient mercadoLivre;
    @Autowired StoreImageDownloader images;

    Account account;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Lojas");
    }

    @Test
    void connectsEncryptsTheSecretAndNeverReturnsIt() throws Exception {
        String body = send(account, put(BASE + "/AMAZON"), amazonBody("super-secreto"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.connected").value(true))
            .andExpect(jsonPath("$.credentialId").value("cred-1"))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("super-secreto");
        assertThat(jdbc.queryForObject("SELECT secret_encrypted FROM store_integrations WHERE tenant_id = ?",
                String.class, account.tenantId())).startsWith("v1:").doesNotContain("super-secreto");

        // Trocar só a tag mantém o segredo salvo; trocar a credencial exige o novo segredo.
        Map<String, Object> onlyTag = amazonBody(null);
        onlyTag.put("partnerTag", "outra-20");
        send(account, put(BASE + "/AMAZON"), onlyTag).andExpect(status().isOk());
        verify(amazon).verify(argThat(c -> c.partnerTag().equals("outra-20") && c.secret().equals("super-secreto")));
        onlyTag.put("credentialId", "cred-2");
        send(account, put(BASE + "/AMAZON"), onlyTag).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("secret-required"));

        send(account, get(BASE), null).andExpect(jsonPath("$[0].partnerTag").value("outra-20"))
            .andExpect(jsonPath("$[1].marketplace").value("SHOPEE")).andExpect(jsonPath("$[1].connected").value(false));
        send(account, delete(BASE + "/AMAZON"), null).andExpect(status().isNoContent());
        send(account, get(BASE), null).andExpect(jsonPath("$[0].connected").value(false));
    }

    @Test
    void refusedCredentialsAreNotSaved() throws Exception {
        doThrow(new StoreException(Reason.CREDENTIALS, "recusou")).when(shopee).verify(any());
        send(account, put(BASE + "/SHOPEE"), Map.of("credentialId", "12345678", "secret", "s"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("store-credentials"));
        send(account, get(BASE), null).andExpect(jsonPath("$[1].connected").value(false));
        send(account, put(BASE + "/SHOPEE"), Map.of("credentialId", "abc", "secret", "s"))
            .andExpect(jsonPath("$.code").value("invalid-credential-id"));
        send(account, put(BASE + "/MAGALU"), Map.of("credentialId", "1", "secret", "s")).andExpect(status().isNotFound());
    }

    @Test
    void eachCompanyUsesItsOwnAccount() throws Exception {
        send(account, put(BASE + "/AMAZON"), amazonBody("segredo-a")).andExpect(status().isOk());
        Account other = TestApi.register(mvc, json, "Outra");
        send(other, get(BASE), null).andExpect(jsonPath("$[0].connected").value(false));
        send(other, get(BASE + "/AMAZON/products").param("q", "fone"), null).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("store-not-connected"));
        send(other, delete(BASE + "/AMAZON"), null).andExpect(status().isNoContent());
        send(account, get(BASE), null).andExpect(jsonPath("$[0].connected").value(true));

        // Segredo copiado para outra empresa direto no banco não é decifrado.
        send(other, put(BASE + "/AMAZON"), amazonBody("segredo-b")).andExpect(status().isOk());
        jdbc.update("UPDATE store_integrations SET secret_encrypted = (SELECT secret_encrypted FROM store_integrations "
                + "WHERE tenant_id = ?) WHERE tenant_id = ?", account.tenantId(), other.tenantId());
        send(other, get(BASE + "/AMAZON/products").param("q", "fone"), null)
            .andExpect(jsonPath("$.code").value("store-reconnect"));
    }

    @Test
    void membersSearchButOnlyAdminsConfigure() throws Exception {
        send(account, put(BASE + "/AMAZON"), amazonBody("s")).andExpect(status().isOk());
        String email = TestApi.uniqueEmail("membro");
        send(account, post("/api/v1/users"), Map.of("name", "Membro", "email", email, "password", "SenhaForte123",
                "role", "TENANT_USER")).andExpect(status().isCreated());
        Account member = TestApi.login(mvc, json, email, "SenhaForte123");
        when(amazon.search(any(), eq("fone"), eq(1))).thenReturn(new StorePage(List.of(product()), 1, true));

        send(member, get(BASE + "/AMAZON/products").param("q", "fone"), null).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].key").value(KEY)).andExpect(jsonPath("$.hasNext").value(true));
        send(member, get(BASE), null).andExpect(jsonPath("$[0].connected").value(true))
            .andExpect(jsonPath("$[0].credentialId").doesNotExist());
        send(member, put(BASE + "/AMAZON"), amazonBody("x")).andExpect(status().isForbidden());
        send(member, delete(BASE + "/AMAZON"), null).andExpect(status().isForbidden());
    }

    @Test
    void importedProductBecomesAnOfferLinkedToTheStore() throws Exception {
        send(account, put(BASE + "/AMAZON"), amazonBody("s")).andExpect(status().isOk());
        when(amazon.find(any(), eq(KEY))).thenReturn(Optional.of(product()));
        when(images.download(any())).thenReturn(Optional.of(jpeg()));

        send(account, get(BASE + "/AMAZON/products").param("q", "https://www.amazon.com.br/x/dp/B0ABCDEFGH?a=1"), null)
            .andExpect(jsonPath("$.items[0].title").value("Fone JBL"));
        JsonNode draft = json.readTree(send(account, post(BASE + "/AMAZON/products/import"), Map.of("key", KEY))
            .andExpect(status().isOk()).andExpect(jsonPath("$.alreadyRegistered").value(false))
            .andReturn().getResponse().getContentAsString());
        assertThat(draft.path("imageId").asText()).isNotEmpty();

        Map<String, Object> offer = new HashMap<>();
        for (String f : List.of("title", "promoPrice", "originalPrice", "productUrl", "marketplace", "imageId",
                "sourceKey", "sourceUrl")) {
            offer.put(f, draft.get(f));
        }
        send(account, post("/api/v1/offers"), offer).andExpect(status().isCreated())
            .andExpect(jsonPath("$.sourceKey").value(KEY)).andExpect(jsonPath("$.priceCheckedAt").exists());

        // Foto inacessível não impede a importação.
        when(images.download(any())).thenReturn(Optional.empty());
        send(account, post(BASE + "/AMAZON/products/import"), Map.of("key", KEY)).andExpect(status().isOk())
            .andExpect(jsonPath("$.imageId").doesNotExist()).andExpect(jsonPath("$.alreadyRegistered").value(true));
        send(account, post(BASE + "/AMAZON/products/import"), Map.of("key", "SHOPEE:1:2"))
            .andExpect(jsonPath("$.code").value("invalid-product"));
        send(account, get(BASE + "/AMAZON/products").param("q", "https://amzn.to/abc"), null)
            .andExpect(jsonPath("$.code").value("invalid-product-link"));
    }

    @Test
    void refusalDuringUseIsShownUntilTheNextSuccessfulTest() throws Exception {
        send(account, put(BASE + "/AMAZON"), amazonBody("s")).andExpect(status().isOk());
        when(amazon.search(any(), any(), eq(1))).thenThrow(new StoreException(Reason.CREDENTIALS, "Conta sem acesso"));
        send(account, get(BASE + "/AMAZON/products").param("q", "fone"), null).andExpect(status().isUnprocessableEntity());
        send(account, get(BASE), null).andExpect(jsonPath("$[0].lastError").value("Conta sem acesso"));

        doNothing().when(amazon).verify(any());
        send(account, post(BASE + "/AMAZON/test"), null).andExpect(status().isOk())
            .andExpect(jsonPath("$.lastError").doesNotExist());
        send(account, get(BASE), null).andExpect(jsonPath("$[0].lastError").doesNotExist());
    }

    @Test
    void mercadoLivreSessionChecksOffersAndStopsWhenTheSiteAsksForVerification() throws Exception {
        String cookies = "ssid=abc; _csrf=" + "x".repeat(3000);
        Map<String, Object> body = Map.of("credentialId", "sessao", "secret", cookies);
        send(account, put(BASE + "/MERCADO_LIVRE"), body).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("sample-offer-required"));

        String key = "MERCADO_LIVRE:MLB123456";
        String url = "https://www.mercadolivre.com.br/p/MLB123456";
        String id = json.readTree(send(account, post("/api/v1/offers"), Map.of("title", "Fone", "promoPrice", "99.90",
                "productUrl", "https://meli.la/abc", "marketplace", "MERCADO_LIVRE", "sourceKey", key, "sourceUrl", url))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        when(mercadoLivre.find(any(), eq(key), eq(url))).thenReturn(Optional.of(new StoreProduct(key, "Fone",
                new BigDecimal("79.90"), null, null, null, true, null, url, url, null, null)));

        String saved = send(account, put(BASE + "/MERCADO_LIVRE"), body).andExpect(status().isOk())
            .andExpect(jsonPath("$.connected").value(true)).andReturn().getResponse().getContentAsString();
        assertThat(saved).doesNotContain("ssid");
        assertThat(jdbc.queryForObject("SELECT secret_encrypted FROM store_integrations WHERE tenant_id = ?",
                String.class, account.tenantId())).startsWith("v1:").doesNotContain("ssid");
        verify(mercadoLivre).find(argThat(c -> c.secret().equals(cookies)), eq(key), eq(url));
        send(account, post("/api/v1/offers/" + id + "/store-check"), null).andExpect(status().isOk())
            .andExpect(jsonPath("$.promoPrice").value(79.9));

        // Pediu verificação: fica marcado e as próximas conferências nem abrem o site.
        when(mercadoLivre.find(any(), any(), any())).thenThrow(new StoreException(Reason.CREDENTIALS, "Pediu verificação"));
        org.mockito.Mockito.clearInvocations(mercadoLivre);
        for (int i = 0; i < 2; i++) {
            send(account, post("/api/v1/offers/" + id + "/store-check"), null)
                .andExpect(jsonPath("$.code").value("store-credentials"));
        }
        verify(mercadoLivre, org.mockito.Mockito.times(1)).find(any(), any(), any());
        send(account, get(BASE), null).andExpect(jsonPath("$[2].lastError").value("Pediu verificação"));

        send(account, get(BASE + "/MERCADO_LIVRE/products").param("q", "fone"), null).andExpect(status().isNotFound());
        send(account, put(BASE + "/MERCADO_LIVRE"), Map.of("credentialId", "sessao", "secret", "a=b\r\nX: y"))
            .andExpect(jsonPath("$.code").value("invalid-credentials-format"));
    }

    @Test
    void checksMercadoLivreByTheAffiliateLinkWithoutAConnectedAccount() throws Exception {
        String link = "https://meli.la/2abcDEF";
        String id = json.readTree(send(account, post("/api/v1/offers"), Map.of("title", "Fone", "promoPrice", "1303.33",
                "productUrl", link, "marketplace", "MERCADO_LIVRE")).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        // A página omite os centavos de valores altos: o preço salvo continua.
        when(mercadoLivre.findByLink(link, null)).thenReturn(shared("1303.00", true));
        send(account, post("/api/v1/offers/" + id + "/store-check"), null).andExpect(status().isOk())
            .andExpect(jsonPath("$.promoPrice").value(1303.33));
        when(mercadoLivre.findByLink(link, null)).thenReturn(shared("1250.00", true));
        send(account, post("/api/v1/offers/" + id + "/store-check"), null)
            .andExpect(jsonPath("$.promoPrice").value(1250));
        when(mercadoLivre.findByLink(link, null)).thenReturn(shared("1250.00", false));
        send(account, post("/api/v1/offers/" + id + "/store-check"), null)
            .andExpect(jsonPath("$.status").value("INACTIVE"))
            .andExpect(jsonPath("$.unavailableReason").value("O produto está esgotado ou pausado no Mercado Livre."));
    }

    private static StoreProduct shared(String price, boolean available) {
        return new StoreProduct(null, "Fone", new BigDecimal(price), null, null, null, available, null, null, null, null, null);
    }

    private static StoreProduct product() {
        return new StoreProduct(KEY, "Fone JBL", new BigDecimal("99.90"), new BigDecimal("149.90"), 33, null, true,
                "https://m.media-amazon.com/images/I/a.jpg", "https://www.amazon.com.br/dp/B0ABCDEFGH",
                "https://www.amazon.com.br/dp/B0ABCDEFGH?tag=loja-20", "Amazon", null);
    }

    private static Map<String, Object> amazonBody(String secret) {
        Map<String, Object> body = new HashMap<>(Map.of("credentialId", "cred-1", "credentialVersion", "3.1",
                "partnerTag", "loja-20"));
        if (secret != null) {
            body.put("secret", secret);
        }
        return body;
    }

    private static byte[] jpeg() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "jpeg", out);
        return out.toByteArray();
    }

    private ResultActions send(Account who, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", who.bearer());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }
}
