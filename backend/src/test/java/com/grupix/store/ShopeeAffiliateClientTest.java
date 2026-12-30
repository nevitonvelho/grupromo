package com.grupix.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.shared.crypto.Tokens;
import com.grupix.store.StoreException.Reason;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ShopeeAffiliateClientTest {

    static final StoreCredentials CREDENTIALS = new StoreCredentials("12345678", "segredo", null, null);

    private final ObjectMapper json = new ObjectMapper();
    private MockRestServiceServer server;
    private ShopeeAffiliateClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ShopeeAffiliateClient(builder.build(), json,
                Clock.fixed(Instant.ofEpochSecond(1_700_000_000L), ZoneOffset.UTC));
    }

    @Test
    void signsTheExactBodyAndEscapesTheSearch() {
        server.expect(requestTo(ShopeeAffiliateClient.API))
            .andExpect(request -> {
                String body = ((MockClientHttpRequest) request).getBodyAsString();
                assertThat(request.getHeaders().getFirst("Authorization")).isEqualTo(
                        "SHA256 Credential=12345678, Timestamp=1700000000, Signature="
                                + Tokens.sha256Hex("12345678" + 1_700_000_000L + body + "segredo"));
                assertThat(json.readTree(body).get("query").asText())
                        .contains("keyword:\"fone \\\"){x}\",sortType:1,page:2,limit:20");
            })
            .andRespond(withSuccess("""
                {"data":{"productOfferV2":{"nodes":[
                  {"itemId":456,"shopId":123,"productName":"Fone","priceMin":"59.9","priceMax":"79.9","priceDiscountRate":40,
                   "imageUrl":"https://cf.shopee.com.br/file/a","productLink":"https://shopee.com.br/product/123/456",
                   "offerLink":"https://s.shopee.com.br/abc","shopName":"Loja","commissionRate":"0.07"}],
                  "pageInfo":{"page":2,"limit":20,"hasNextPage":true}}}}""", MediaType.APPLICATION_JSON));
        StorePage page = client.search(CREDENTIALS, "fone \"){x}", 2);
        server.verify();
        StoreProduct p = page.items().get(0);
        assertThat(page.hasNext()).isTrue();
        assertThat(p.key()).isEqualTo("SHOPEE:123:456");
        assertThat(p.price()).isEqualByComparingTo("59.90");
        assertThat(p.originalPrice()).isNull(); // a Shopee só informa o percentual
        assertThat(p.discountPercent()).isEqualTo(40);
        assertThat(p.priceNote()).isEqualTo("Menor preço entre as variações");
        assertThat(p.commissionPercent()).isEqualByComparingTo("7");
        assertThat(p.affiliateUrl()).isEqualTo("https://s.shopee.com.br/abc");
    }

    @Test
    void resolvesShortLinksOnlyInsideTheStore() {
        String link = "https://s.shopee.com.br/abc";
        redirect(link, "https://shopee.com.br/opaanlp/123/456?x=1");
        assertThat(client.resolve(link)).contains("SHOPEE:123:456"); // sem abrir a página do produto
        server.verify();
        for (String target : new String[] {"https://shopee.com.br.evil.test/opaanlp/1/2", "http://169.254.169.254/", "/m/cupons"}) {
            setUp();
            redirect(link, target);
            if (target.startsWith("/")) {
                server.expect(requestTo("https://s.shopee.com.br/m/cupons")).andRespond(withSuccess());
            }
            assertThat(client.resolve(link)).isEmpty();
            server.verify();
        }
        assertThat(ProductLinkFinder.find("Olha (https://s.shopee.com.br/abc). *https://shopee.com.br/x-i.1.2* https://evil.test/s.shopee.com.br/z"))
                .containsExactly("https://s.shopee.com.br/abc", "https://shopee.com.br/x-i.1.2");
    }

    private void redirect(String from, String to) {
        server.expect(requestTo(from)).andRespond(org.springframework.test.web.client.response.MockRestResponseCreators
                .withStatus(org.springframework.http.HttpStatus.MOVED_PERMANENTLY).location(java.net.URI.create(to)));
    }

    @Test
    void errorsComeWithHttp200() {
        assertError(10020, Reason.CREDENTIALS);
        assertError(10035, Reason.CREDENTIALS);
        assertError(10030, Reason.THROTTLED);
        assertError(10000, Reason.UNAVAILABLE);
    }

    private void assertError(int code, Reason reason) {
        setUp();
        server.expect(requestTo(ShopeeAffiliateClient.API)).andRespond(withSuccess(
                "{\"errors\":[{\"message\":\"m\",\"extensions\":{\"code\":" + code + "}}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.verify(CREDENTIALS)).isInstanceOfSatisfying(StoreException.class,
                e -> assertThat(e.reason()).isEqualTo(reason));
    }
}
