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

    static final StoreCredentials SESSION = new StoreCredentials("sessao", "ssid=abc; _csrf=x", null, null);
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
    void readsTheMainPriceWithTheSession() {
        server.expect(requestTo(URL)).andExpect(header("Cookie", "ssid=abc; _csrf=x")).andRespond(withSuccess("""
                <h1 class="ui-pdp-title">Lavadora</h1><div class="ui-pdp-price__main-container">
                <s class="ui-pdp-price__original-value andes-money-amount andes-money-amount--previous">
                  <span class="andes-money-amount__fraction">2.499</span></s>
                <div class="ui-pdp-price__second-line"><span class="andes-money-amount">
                  <span class="andes-money-amount__fraction">1.299</span><span class="andes-money-amount__cents">90</span></span></div></div>
                <div class="andes-message">Outra cor sem estoque</div>""", HTML));
        StoreProduct p = client.find(SESSION, KEY, URL).orElseThrow();
        assertThat(p.price()).isEqualByComparingTo("1299.90");
        assertThat(p.originalPrice()).isEqualByComparingTo("2499");
        assertThat(p.available()).isTrue();
    }

    @Test
    void fallsBackToStructuredDataAndRecognizesSoldOut() {
        page("<h1 class='ui-pdp-title'>A</h1><script type='application/ld+json'>{\"@type\":\"Product\",\"offers\":"
                + "{\"price\":59.9,\"priceCurrency\":\"BRL\",\"availability\":\"https://schema.org/InStock\"}}</script>");
        assertThat(client.find(SESSION, KEY, URL).orElseThrow().price()).isEqualByComparingTo("59.90");

        page("<h1 class='ui-pdp-title'>A</h1><div class='ui-pdp-message'>Anúncio pausado</div>");
        assertThat(client.find(SESSION, KEY, URL).orElseThrow().available()).isFalse();

        // Sem preço e sem aviso: não dá para afirmar que esgotou.
        page("<h1 class='ui-pdp-title'>A</h1>");
        StoreProduct unknown = client.find(SESSION, KEY, URL).orElseThrow();
        assertThat(unknown.available()).isTrue();
        assertThat(unknown.price()).isNull();

        setUp();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(client.find(SESSION, KEY, URL)).isEmpty();
    }

    @Test
    void stopsWhenTheSiteAsksForVerification() {
        redirect("https://www.mercadolivre.com.br/gz/account-verification?go=x");
        assertReason(Reason.CREDENTIALS);
        redirect("https://www.mercadolivre.com.br/jms/mlb/lgz/login?go=x");
        assertThatThrownBy(() -> client.find(SESSION, KEY, URL)).hasMessageContaining("não aceitou o login");
        page("<h1 class='ui-pdp-title'>A</h1><div class='g-recaptcha'></div>");
        assertThat(client.find(SESSION, KEY, URL)).isPresent(); // o produto apareceu: não é bloqueio
        page("<form action='/captcha/check'></form>");
        assertReason(Reason.CREDENTIALS);
        setUp();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertReason(Reason.CREDENTIALS);
    }

    @Test
    void neverSendsTheSessionToAnotherSiteNorUsesAnotherProduct() {
        // Sem outra expectativa no servidor: uma segunda chamada falharia o teste.
        for (String target : new String[] {"https://mercadolivre.com.br.evil.test/p/MLB123456",
                "http://www.mercadolivre.com.br/p/MLB123456", "https://evilmercadolivre.com.br/p/MLB123456"}) {
            redirect(target);
            assertReason(Reason.UNAVAILABLE);
            server.verify();
        }
        redirect("/p/MLB1234567");
        server.expect(requestTo("https://www.mercadolivre.com.br/p/MLB1234567"))
                .andRespond(withSuccess("<h1 class='ui-pdp-title'>Outro</h1>", HTML));
        assertReason(Reason.UNAVAILABLE);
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

    private void page(String html) {
        setUp();
        server.expect(requestTo(URL)).andRespond(withSuccess(html, HTML));
    }

    private void redirect(String target) {
        setUp();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND).location(URI.create(target)));
    }

    private void assertReason(Reason reason) {
        assertThatThrownBy(() -> client.find(SESSION, KEY, URL)).isInstanceOfSatisfying(StoreException.class,
                e -> assertThat(e.reason()).isEqualTo(reason));
    }
}
