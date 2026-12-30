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
