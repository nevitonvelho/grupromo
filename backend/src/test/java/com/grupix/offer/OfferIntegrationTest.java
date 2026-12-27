package com.grupix.offer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.media.MediaService;
import com.grupix.support.IntegrationTest;
import com.grupix.support.TestApi;
import com.grupix.support.TestApi.Account;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class OfferIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MediaService mediaService;

    Account account;

    @BeforeEach
    void setUp() throws Exception {
        account = TestApi.register(mvc, json, "Ofertas");
    }

    @Test
    void deletesManyByFilterWithoutTouchingOtherCompanies() throws Exception {
        create(account, offer("A", "https://produto.mercadolivre.com.br/MLB-1").with("promoPrice", 1));
        create(account, offer("B", "https://produto.mercadolivre.com.br/MLB-2").with("promoPrice", 1));
        create(account, offer("C", "https://www.amazon.com.br/dp/B0X").with("promoPrice", 1));
        Account other = TestApi.register(mvc, json, "Outra");
        String foreign = create(other, offer("D", "https://produto.mercadolivre.com.br/MLB-3").with("promoPrice", 1)).get("id").asText();

        JsonNode ids = json.readTree(mvc.perform(auth(get("/api/v1/offers/ids?marketplace=MERCADO_LIVRE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(ids).hasSize(2);
        ((com.fasterxml.jackson.databind.node.ArrayNode) ids).add(foreign);
        mvc.perform(auth(post("/api/v1/offers/bulk-delete")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":" + ids + "}")).andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(2));
        assertThat(titles(list(account, ""))).containsExactly("C");
        assertThat(titles(list(other, ""))).containsExactly("D");
        mvc.perform(auth(post("/api/v1/offers/bulk-delete")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[]}")).andExpect(status().isBadRequest());
    }

    @Test
    void createWithImageListSearchDuplicateAndDelete() throws Exception {
        String imageId = upload(account, png(40, 30), "foto.png").get("id").asText();

        JsonNode created = create(account, offer("Fone Bluetooth", "https://www.amazon.com.br/dp/B0X?tag=x")
                .with("originalPrice", 299.90).with("promoPrice", 179.90).with("coupon", "FONE40")
                .with("category", "Eletrônicos").with("imageId", imageId));
        assertThat(created.get("marketplace").asText()).isEqualTo("AMAZON"); // detectado pelo link
        assertThat(created.get("discountPercent").asInt()).isEqualTo(40);
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        String id = created.get("id").asText();

        create(account, offer("Tênis de corrida", "https://produto.mercadolivre.com.br/MLB-1").with("promoPrice", 199));
        create(account, offer("Cadeira gamer", "https://minhaloja.com/cadeira").with("promoPrice", 899)
                .with("status", "INACTIVE"));

        assertThat(titles(list(account, ""))).containsExactly("Cadeira gamer", "Tênis de corrida", "Fone Bluetooth");
        assertThat(titles(list(account, "&marketplace=MERCADO_LIVRE"))).containsExactly("Tênis de corrida");
        assertThat(titles(list(account, "&search=fone40"))).containsExactly("Fone Bluetooth"); // pelo cupom
        assertThat(titles(list(account, "&status=INACTIVE"))).containsExactly("Cadeira gamer");
        assertThat(list(account, "").get("items").get(0).get("marketplace").asText()).isEqualTo("OTHER");
        mvc.perform(auth(get("/api/v1/offers/categories"))).andExpect(jsonPath("$[0]").value("Eletrônicos"));

        JsonNode copy = json.readTree(mvc.perform(auth(post("/api/v1/offers/" + id + "/duplicate")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(copy.get("title").asText()).isEqualTo("Fone Bluetooth (cópia)");
        assertThat(copy.get("imageId").asText()).isEqualTo(imageId);
        assertThat(copy.get("id").asText()).isNotEqualTo(id);

        mvc.perform(auth(put("/api/v1/offers/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(offer("Fone Bluetooth Pro", "https://amzn.to/abc")
                                .with("promoPrice", 150).with("marketplace", "SHOPEE"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.marketplace").value("SHOPEE")) // escolha manual prevalece
            .andExpect(jsonPath("$.imageId").doesNotExist())
            .andExpect(jsonPath("$.discountPercent").doesNotExist());

        mvc.perform(auth(delete("/api/v1/offers/" + id))).andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/v1/offers/" + id))).andExpect(status().isNotFound());
        assertThat(list(account, "").get("total").asInt()).isEqualTo(3);
    }

    @Test
    void rejectsInvalidPricesLinksAndFields() throws Exception {
        expect422(offer("A", "https://loja.com/a").with("originalPrice", 100).with("promoPrice", 100), "invalid-price");
        expect422(offer("A", "javascript:alert(1)").with("promoPrice", 10), "invalid-url");
        expect422(offer("A", "ftp://loja.com/a").with("promoPrice", 10), "invalid-url");
        expect422(offer("A", "https://localhost/a").with("promoPrice", 10), "invalid-url");
        mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"productUrl\":\"https://a.com\",\"promoPrice\":-1}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.title").exists())
            .andExpect(jsonPath("$.errors.promoPrice").exists());
    }

    @Test
    void imagesAreValidatedByContentAndReencoded() throws Exception {
        // Não é imagem, ainda que o nome e o tipo digam que sim
        mvc.perform(auth(multipart("/api/v1/media").file(new MockMultipartFile("file", "x.png", "image/png",
                        "<svg onload=alert(1)>".getBytes()))))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("invalid-image"));
        // Dimensões acima do limite são recusadas antes de decodificar
        mvc.perform(auth(multipart("/api/v1/media").file(new MockMultipartFile("file", "g.png", "image/png",
                        png(4097, 1)))))
            .andExpect(status().isUnprocessableEntity());

        // PNG com conteúdo extra anexado: o arquivo salvo é recodificado (sem o anexo)
        byte[] original = png(10, 10);
        byte[] withTrailer = concat(original, "<?php echo 1; ?>".getBytes());
        JsonNode media = upload(account, withTrailer, "a.png");
        assertThat(media.get("width").asInt()).isEqualTo(10);
        byte[] served = mvc.perform(auth(get("/api/v1/media/" + media.get("id").asText())))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("private")))
            .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(served)).doesNotContain("php");
        assertThat(ImageIO.read(new ByteArrayInputStream(served)).getWidth()).isEqualTo(10);

        // JPEG é aceito e devolvido como JPEG
        JsonNode jpeg = upload(account, jpeg(20, 20), "f.jpg");
        assertThat(jpeg.get("contentType").asText()).isEqualTo("image/jpeg");
    }

    @Test
    void offersAndImagesOfAnotherCompanyAreInaccessible() throws Exception {
        String imageId = upload(account, png(5, 5), "p.png").get("id").asText();
        String id = create(account, offer("Privada", "https://loja.com/p").with("promoPrice", 10)).get("id").asText();

        Account other = TestApi.register(mvc, json, "Outra");
        MockHttpServletRequestBuilder[] attempts = {
            get("/api/v1/offers/" + id),
            put("/api/v1/offers/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer("Hack", "https://a.com/x").with("promoPrice", 1))),
            post("/api/v1/offers/" + id + "/duplicate"),
            delete("/api/v1/offers/" + id),
            get("/api/v1/media/" + imageId),
            // usar a imagem de outra empresa numa oferta própria
            post("/api/v1/offers").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(offer("Minha", "https://a.com/x").with("promoPrice", 1)
                        .with("imageId", imageId))),
            post("/api/v1/templates/preview").contentType(MediaType.APPLICATION_JSON)
                .content("{\"offerId\":\"" + id + "\"}"),
        };
        for (MockHttpServletRequestBuilder attempt : attempts) {
            mvc.perform(attempt.header(HttpHeaders.AUTHORIZATION, other.bearer())).andExpect(status().isNotFound());
        }
        assertThat(list(other, "").get("total").asInt()).isZero();
        assertThat(list(account, "").get("items").get(0).get("title").asText()).isEqualTo("Privada");
    }

    @Test
    void unusedImagesAreCleanedUpButImagesInUseAreKept() throws Exception {
        String used = upload(account, png(5, 5), "u.png").get("id").asText();
        String orphan = upload(account, png(5, 5), "o.png").get("id").asText();
        create(account, offer("Com imagem", "https://loja.com/i").with("promoPrice", 10).with("imageId", used));
        jdbc.update("update media_files set created_at = now() - interval '2 days' where id in (?::uuid, ?::uuid)",
                used, orphan);

        mediaService.deleteOrphans();

        mvc.perform(auth(get("/api/v1/media/" + used))).andExpect(status().isOk());
        mvc.perform(auth(get("/api/v1/media/" + orphan))).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------------------------------

    static final class Body extends HashMap<String, Object> {
        Body with(String key, Object value) {
            put(key, value);
            return this;
        }
    }

    static Body offer(String title, String url) {
        Body b = new Body();
        b.put("title", title);
        b.put("productUrl", url);
        return b;
    }

    private void expect422(Map<String, Object> body, String code) throws Exception {
        mvc.perform(auth(post("/api/v1/offers")).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value(code));
    }

    private JsonNode create(Account owner, Map<String, Object> body) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/offers").header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode list(Account owner, String query) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/offers?size=100" + query)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static java.util.List<String> titles(JsonNode page) {
        java.util.List<String> t = new java.util.ArrayList<>();
        page.get("items").forEach(i -> t.add(i.get("title").asText()));
        return t;
    }

    private JsonNode upload(Account owner, byte[] content, String name) throws Exception {
        return json.readTree(mvc.perform(multipart("/api/v1/media")
                        .file(new MockMultipartFile("file", name, "application/octet-stream", content))
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header(HttpHeaders.AUTHORIZATION, account.bearer());
    }

    static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    static byte[] jpeg(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpeg", out);
        return out.toByteArray();
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
