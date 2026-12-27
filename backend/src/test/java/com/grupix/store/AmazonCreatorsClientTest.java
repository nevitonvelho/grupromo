package com.grupix.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.store.StoreException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Contrato com a Creators API, conforme a documentação oficial (12/2026). */
class AmazonCreatorsClientTest {

    static final StoreCredentials V3 = new StoreCredentials("id", "secret", "3.1", "loja-20");
    static final String TOKEN = "{\"access_token\":\"Atc|1\",\"token_type\":\"bearer\",\"expires_in\":3600}";
    static final String LWA = "https://api.amazon.com/auth/o2/token";

    private MockRestServiceServer server;
    private AmazonCreatorsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AmazonCreatorsClient(builder.build(), new ObjectMapper());
    }

    @Test
    void searchesInBrazilAndReusesTheToken() {
        server.expect(once(), requestTo(LWA))
            .andExpect(jsonPath("$.grant_type").value("client_credentials"))
            .andExpect(jsonPath("$.client_id").value("id"))
            .andExpect(jsonPath("$.client_secret").value("secret"))
            .andExpect(jsonPath("$.scope").value("creatorsapi::default"))
            .andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        for (int i = 0; i < 2; i++) {
            server.expect(once(), requestTo(AmazonCreatorsClient.API + "searchItems"))
                .andExpect(header("Authorization", "Bearer Atc|1"))
                .andExpect(header("x-marketplace", "www.amazon.com.br"))
                .andExpect(jsonPath("$.marketplace").value("www.amazon.com.br"))
                .andExpect(jsonPath("$.partnerTag").value("loja-20"))
                .andExpect(jsonPath("$.keywords").value("fone"))
                .andRespond(withSuccess("""
                    {"searchResult":{"totalResultCount":25,"items":[
                      {"asin":"B0ABCDEFGH","detailPageURL":"https://www.amazon.com.br/dp/B0ABCDEFGH?tag=loja-20",
                       "images":{"primary":{"large":{"url":"https://m.media-amazon.com/images/I/a.jpg"}}},
                       "itemInfo":{"title":{"displayValue":"Fone"}},
                       "offersV2":{"listings":[
                         {"type":"SUBSCRIBE_AND_SAVE","price":{"money":{"amount":80,"currency":"BRL"}}},
                         {"isBuyBoxWinner":true,"availability":{"type":"IN_STOCK"},
                          "dealDetails":{"accessType":"PRIME_EXCLUSIVE"},"merchantInfo":{"name":"Amazon.com.br"},
                          "price":{"money":{"amount":99.9,"currency":"BRL"},
                            "savingBasis":{"money":{"amount":149.9,"currency":"BRL"}},"savings":{"percentage":33}}}]}},
                      {"asin":"B0SEMOFERT","detailPageURL":"https://www.amazon.com.br/dp/B0SEMOFERT?tag=loja-20",
                       "images":null,"itemInfo":{"title":{"displayValue":"Esgotado"}},"offersV2":null}]}}""",
                    MediaType.APPLICATION_JSON));
        }
        client.search(V3, "fone", 1);
        StorePage page = client.search(V3, "fone", 1);
        server.verify();

        assertThat(page.hasNext()).isTrue();
        StoreProduct p = page.items().get(0);
        assertThat(p.key()).isEqualTo("AMAZON:B0ABCDEFGH");
        assertThat(p.price()).isEqualByComparingTo("99.90");
        assertThat(p.originalPrice()).isEqualByComparingTo("149.90");
        assertThat(p.discountPercent()).isEqualTo(33);
        assertThat(p.priceNote()).contains("Prime");
        assertThat(p.available()).isTrue();
        assertThat(p.affiliateUrl()).contains("tag=loja-20");
        assertThat(page.items().get(1).price()).isNull();
        assertThat(page.items().get(1).available()).isFalse();
    }

    @Test
    void version2UsesCognitoAndSendsTheVersion() {
        server.expect(requestTo("https://creatorsapi.auth.us-east-1.amazoncognito.com/oauth2/token"))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
            .andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "getItems"))
            .andExpect(header("Authorization", "Bearer Atc|1, Version 2.1"))
            .andExpect(jsonPath("$.itemIds[0]").value("B0ABCDEFGH"))
            .andRespond(withSuccess("{\"itemsResult\":null,\"errors\":[{\"code\":\"ItemNotAccessible\"}]}", MediaType.APPLICATION_JSON));
        assertThat(client.find(new StoreCredentials("id", "secret", "2.1", "loja-20"), "AMAZON:B0ABCDEFGH")).isEmpty();
        server.verify();
    }

    @Test
    void expiredTokenIsRenewedOnce() {
        server.expect(requestTo(LWA)).andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "searchItems")).andRespond(error(HttpStatus.UNAUTHORIZED, "TokenExpired"));
        server.expect(requestTo(LWA)).andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "searchItems")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThat(client.search(V3, "fone", 1).items()).isEmpty();
        server.verify();
    }

    @Test
    void explainsWhyAmazonRefused() {
        server.expect(requestTo(LWA)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_client\"}"));
        assertReason(Reason.CREDENTIALS, "recusou");

        setUp();
        server.expect(requestTo(LWA)).andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "searchItems")).andRespond(error(HttpStatus.FORBIDDEN, "AssociateNotEligible"));
        assertReason(Reason.CREDENTIALS, "10 vendas");

        setUp();
        server.expect(requestTo(LWA)).andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "searchItems")).andRespond(error(HttpStatus.BAD_REQUEST, "InvalidPartnerTag"));
        assertReason(Reason.CREDENTIALS, "tag");

        setUp();
        server.expect(requestTo(LWA)).andRespond(withSuccess(TOKEN, MediaType.APPLICATION_JSON));
        server.expect(requestTo(AmazonCreatorsClient.API + "searchItems")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertReason(Reason.THROTTLED, "limitou");
    }

    private void assertReason(Reason reason, String text) {
        assertThatThrownBy(() -> client.verify(V3)).isInstanceOfSatisfying(StoreException.class,
                e -> assertThat(e.reason()).isEqualTo(reason)).hasMessageContaining(text);
    }

    private static org.springframework.test.web.client.ResponseCreator error(HttpStatus status, String reason) {
        return withStatus(status).contentType(MediaType.APPLICATION_JSON)
                .body("{\"type\":\"X\",\"message\":\"m\",\"reason\":\"" + reason + "\"}");
    }
}
