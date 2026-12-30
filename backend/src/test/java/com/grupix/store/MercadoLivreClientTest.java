package com.grupix.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.store.StoreException.Reason;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MercadoLivreClientTest {

    static final StoreCredentials SESSION = new StoreCredentials("sessao", "ssid=abc; _csrf=x1", null, "loja");
    static final String KEY = "MERCADO_LIVRE:MLB123456";
    static final String URL = "https://www.mercadolivre.com.br/p/MLB123456";
    static final MediaType HTML = new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8);

    private MockRestServiceServer server;
    private MercadoLivreClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new MercadoLivreClient(builder.build(), new ObjectMapper());
    }

    @Test
    void createsTheCompanyLinkWithTheSession() {
        server.expect(requestTo(MercadoLivreClient.LINKS_API)).andExpect(header("Cookie", "ssid=abc; _csrf=x1"))
                .andExpect(header("x-csrf-token", "x1"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.content()
                        .json("{\"url\":\"" + URL + "\",\"tag\":\"loja\"}"))
                .andRespond(withSuccess("{\"short_url\":\"https://meli.la/1novoXY\"}", MediaType.APPLICATION_JSON));
        assertThat(client.createLink(SESSION, URL)).isEqualTo("https://meli.la/1novoXY");
        assertThatThrownBy(() -> client.createLink(new StoreCredentials("sessao", "ssid=abc", null, "loja"), URL))
                .hasMessageContaining("incompleto");
    }

    @Test
    void stopsWhenTheSiteRefusesTheSession() {
        refuse(withStatus(HttpStatus.FORBIDDEN), Reason.CREDENTIALS, "HTTP 403");
        refuse(withStatus(HttpStatus.FOUND).location(URI.create("https://www.mercadolivre.com.br/gz/account-verification?go=x")),
                Reason.CREDENTIALS, "verificação de segurança");
        refuse(withStatus(HttpStatus.TOO_MANY_REQUESTS), Reason.THROTTLED, "limitou");
        refuse(withSuccess("{\"short_url\":\"https://evil.test/x\"}", MediaType.APPLICATION_JSON), Reason.UNAVAILABLE, "não gerou");
        refuse(withSuccess("<html>login</html>", HTML), Reason.UNAVAILABLE, "não gerou");
    }

    private void refuse(org.springframework.test.web.client.ResponseCreator answer, Reason reason, String message) {
        setUp();
        server.expect(requestTo(MercadoLivreClient.LINKS_API)).andRespond(answer);
        assertThatThrownBy(() -> client.createLink(SESSION, URL)).hasMessageContaining(message)
                .isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.reason()).isEqualTo(reason));
        server.verify(); // não segue redirecionamentos com os cookies nem insiste
    }

    @Test
    void recognizesProductPagesAndLargePhotos() {
        assertThat(MercadoLivreClient.productPage("https://produto.mercadolivre.com.br/MLB-123456-fone-_JM?x=1#y"))
                .contains("https://produto.mercadolivre.com.br/MLB-123456-fone-_JM");
        assertThat(MercadoLivreClient.keyOf("https://produto.mercadolivre.com.br/MLB-123456-fone-_JM")).contains(KEY);
        assertThat(MercadoLivreClient.productPage("https://www.mercadolivre.com.br/ofertas")).isEmpty();
        assertThat(MercadoLivreClient.productPage("https://evil.test/p/MLB123456")).isEmpty();
        assertThat(ProductLinkFinder.find("*https://meli.la/1aBcD* http://produto.mercadolivre.com.br/MLB-1-x https://nomercadolivre.com.br/p/MLB1"))
                .containsExactly("https://meli.la/1aBcD", "https://produto.mercadolivre.com.br/MLB-1-x");
        assertThat(CloneProducts.largeJpeg("https://http2.mlstatic.com/D_NQ_NP_1-MLB2_3-P.webp"))
                .isEqualTo("https://http2.mlstatic.com/D_NQ_NP_1-MLB2_3-F.jpg");
    }

    @Test
    void readsTheAffiliateTagFromTheShortLink() {
        server.expect(requestTo(LINK)).andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY).location(
                URI.create("https://www.mercadolivre.com.br/social/loja?matt_word=loja-1&matt_tool=2")));
        assertThat(client.tagOf(LINK)).contains("loja-1");
        assertThat(client.tagOf("https://evil.test/x")).isEmpty();
    }

    static final String LINK = "https://meli.la/2abcDEF";
    static final String SOCIAL = "https://www.mercadolivre.com.br/social/loja?matt_word=loja";

    @Test
    void readsWhatTheCustomerSeesInTheShareLinkWithoutLogin() {
        share("<div class='poly-price__current'>" + money("165", "50") + "</div>", "");
        StoreProduct p = client.findByLink(LINK, KEY);
        assertThat(p.price()).isEqualByComparingTo("165.50");
        assertThat(p.originalPrice()).isEqualByComparingTo("1204");
        assertThat(p.title()).isEqualTo("Pausado Relógio");
        assertThat(p.available()).isTrue(); // "Pausado" só no título não conta
        assertThat(p.pageUrl()).isEqualTo("https://www.mercadolivre.com.br/x/p/MLB123456");
        assertThat(p.imageUrl()).isEqualTo("https://http2.mlstatic.com/a.webp");

        share("<div class='poly-price__current'>" + money("485", "64") + " no Pix</div>",
                "ou " + money("1.511", "20") + " em outros meios");
        assertThat(client.findByLink(LINK, null).price()).isEqualByComparingTo("1511.20");
        assertThat(share("", "Anúncio pausado").findByLink(LINK, "MERCADO_LIVRE:MLB999999").available()).isFalse();
    }

    @Test
    void refusesShareLinksWithoutTheExpectedProduct() {
        share("<div class='poly-price__current'>" + money("10", "00") + "</div>", "");
        assertThatThrownBy(() -> client.findByLink(LINK, "MERCADO_LIVRE:MLB12345")).hasMessageContaining("outro produto");
        for (String target : new String[] {"https://evil.test/social/x", "http://www.mercadolivre.com.br/social/x",
                "https://www.mercadolivre.com.br/gz/account-verification"}) {
            setUp();
            server.expect(requestTo(LINK)).andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY).location(URI.create(target)));
            assertThatThrownBy(() -> client.findByLink(LINK, KEY)).isInstanceOf(StoreException.class);
            server.verify();
        }
        assertThat(MercadoLivreClient.isShareLink("https://meli.la.evil.test/2abcDEF")).isFalse();
    }

    private MercadoLivreClient share(String price, String after) {
        setUp();
        server.expect(requestTo(LINK)).andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                .headerDoesNotExist("Cookie")).andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY).location(URI.create(SOCIAL)));
        server.expect(requestTo(SOCIAL)).andRespond(withSuccess("""
                <meta property="og:image" content="https://http2.mlstatic.com/a.webp">
                <section class="rl-card-featured"><div class="poly-card">
                <a class="poly-component__title" href="https://www.mercadolivre.com.br/x/p/MLB123456?pdp_filters=item_id%3AMLB777777">Pausado Relógio</a>
                <div class="poly-component__price"><s class="andes-money-amount andes-money-amount--previous">
                <span class="andes-money-amount__fraction">1.204</span></s>""" + price + after + """
                </div></div></section>
                <div class="poly-card"><a class="poly-component__title" href="/p/MLB1">Outro</a>Esgotado</div>""", HTML));
        return client;
    }

    private static String money(String whole, String cents) {
        return "<span class='andes-money-amount'><span>R$</span><span class='andes-money-amount__fraction'>" + whole
                + "</span><span>,</span><span class='andes-money-amount__cents'>" + cents + "</span></span>";
    }
}
