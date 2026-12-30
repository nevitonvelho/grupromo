package com.grupix.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.offer.Marketplace;
import com.grupix.shared.crypto.Tokens;
import com.grupix.store.StoreException.Reason;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Shopee Affiliate Open API do Brasil (GraphQL).
 *
 * <p>Cada chamada é assinada com SHA-256 de {@code appId + timestamp + corpo + segredo}; o corpo enviado
 * precisa ser exatamente o assinado. Os erros vêm com HTTP 200, em {@code errors[].extensions.code}.
 */
@Component
public class ShopeeAffiliateClient implements StoreClient {

    private static final Logger log = LoggerFactory.getLogger(ShopeeAffiliateClient.class);
    static final String API = "https://open-api.affiliate.shopee.com.br/graphql";
    static final int PAGE_SIZE = 20;
    private static final int MAX_HOPS = 4;
    private static final Set<String> LINK_HOSTS = Set.of("shopee.com.br", "s.shopee.com.br", "br.shp.ee", "shp.ee", "shope.ee");
    private static final String FIELDS = "nodes{itemId shopId productName priceMin priceMax priceDiscountRate "
            + "imageUrl productLink offerLink shopName commissionRate} pageInfo{page limit hasNextPage}";

    private final RestClient http;
    private final ObjectMapper json;
    private final Clock clock;

    @Autowired
    public ShopeeAffiliateClient(RestClient.Builder builder, ObjectMapper json) {
        this(builder.clone().requestFactory(StoreHttp.requestFactory()).build(), json, Clock.systemUTC());
    }

    ShopeeAffiliateClient(RestClient http, ObjectMapper json, Clock clock) {
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void verify(StoreCredentials c) {
        call(c, "{productOfferV2(limit:1){nodes{itemId}}}");
    }

    @Override
    public StorePage search(StoreCredentials c, String keywords, int page) {
        JsonNode result = call(c, "{productOfferV2(keyword:" + write(keywords) + ",sortType:1,page:" + page
                + ",limit:" + PAGE_SIZE + "){" + FIELDS + "}}");
        return new StorePage(products(result), page, result.path("pageInfo").path("hasNextPage").asBoolean(false));
    }

    @Override
    public Optional<StoreProduct> find(StoreCredentials c, String key) {
        String[] parts = key.split(":");
        // Long.parseLong garante que só números entram na consulta.
        long shop = Long.parseLong(parts[1]);
        long item = Long.parseLong(parts[2]);
        JsonNode result = call(c, "{productOfferV2(shopId:" + shop + ",itemId:" + item + ",limit:1){" + FIELDS + "}}");
        return products(result).stream().filter(p -> p.key().equals(key)).findFirst();
    }

    /**
     * Produto por trás de um link da Shopee (curto ou completo), seguindo só redirecionamentos entre endereços https
     * da própria loja. Vazio = não leva a um produto.
     */
    public Optional<String> resolve(String link) {
        try {
            URI uri = URI.create(link);
            for (int hop = 0; hop < MAX_HOPS && isShopee(uri); hop++) {
                Optional<String> key = ProductLinks.key(Marketplace.SHOPEE, uri.toString());
                if (key.isPresent()) {
                    return key;
                }
                URI current = uri;
                String next = http.get().uri(current).header("User-Agent", "Mozilla/5.0")
                        .exchange((request, response) -> {
                            int status = response.getStatusCode().value();
                            if (status == 429 || status >= 500) {
                                throw unavailable();
                            }
                            return status >= 300 && status < 400 ? response.getHeaders().getFirst("Location") : null;
                        });
                if (next == null) {
                    return Optional.empty();
                }
                uri = current.resolve(next);
            }
            return Optional.empty();
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        } catch (RestClientException ex) {
            log.warn("Shopee (link): {}", ex.getClass().getSimpleName());
            throw unavailable();
        }
    }

    static boolean isLink(String link) {
        try {
            return isShopee(URI.create(link));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static boolean isShopee(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1 && uri.getUserInfo() == null
                && LINK_HOSTS.contains(host);
    }

    private JsonNode call(StoreCredentials c, String query) {
        String body = write(Map.of("query", query));
        long timestamp = clock.instant().getEpochSecond();
        String signature = Tokens.sha256Hex(c.id() + timestamp + body + c.secret());
        JsonNode response;
        try {
            response = http.post().uri(API)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "SHA256 Credential=" + c.id() + ", Timestamp=" + timestamp
                            + ", Signature=" + signature)
                    .body(body.getBytes(StandardCharsets.UTF_8))
                    .retrieve().body(JsonNode.class);
        } catch (RestClientException ex) {
            log.warn("Shopee: {}", ex.getClass().getSimpleName());
            throw unavailable();
        }
        if (response == null) {
            throw unavailable();
        }
        JsonNode errors = response.path("errors");
        if (errors.isArray() && !errors.isEmpty()) {
            int code = errors.get(0).path("extensions").path("code").asInt(0);
            log.warn("Shopee: erro {}", code);
            throw translate(code);
        }
        JsonNode result = response.path("data").path("productOfferV2");
        if (!result.isObject()) {
            throw unavailable();
        }
        return result;
    }

    private static StoreException translate(int code) {
        return switch (code) {
            case 10020 -> new StoreException(Reason.CREDENTIALS,
                    "A Shopee recusou as credenciais. Confira o App ID e a senha da API.");
            case 10030 -> new StoreException(Reason.THROTTLED,
                    "A Shopee limitou as consultas desta conta. Aguarde um pouco e tente de novo.");
            case 10031, 10032, 10033, 10034, 10035 -> new StoreException(Reason.CREDENTIALS,
                    "Esta conta não tem acesso à API de afiliados da Shopee. Confira o App ID ou peça a liberação no portal de afiliados.");
            default -> unavailable();
        };
    }

    private static List<StoreProduct> products(JsonNode result) {
        List<StoreProduct> products = new ArrayList<>();
        for (JsonNode node : result.path("nodes")) {
            String item = node.path("itemId").asText("");
            String shop = node.path("shopId").asText("");
            String title = node.path("productName").asText("").strip();
            String link = node.path("offerLink").asText("");
            if (item.isEmpty() || shop.isEmpty() || title.isEmpty() || link.isEmpty()) {
                continue;
            }
            BigDecimal min = decimal(node.path("priceMin"));
            BigDecimal max = decimal(node.path("priceMax"));
            int discount = node.path("priceDiscountRate").asInt(0);
            BigDecimal commission = decimal(node.path("commissionRate"));
            String image = node.path("imageUrl").asText("");
            products.add(new StoreProduct("SHOPEE:" + shop + ":" + item, title,
                    min == null ? null : min.setScale(2, RoundingMode.HALF_UP), null,
                    discount > 0 && discount < 100 ? discount : null,
                    min != null && max != null && max.compareTo(min) > 0 ? "Menor preço entre as variações" : null,
                    true, image.isEmpty() ? null : image,
                    "https://shopee.com.br/product/" + shop + "/" + item, link,
                    node.path("shopName").asText("").isBlank() ? null : node.path("shopName").asText().strip(),
                    commission == null ? null : commission.movePointRight(2).setScale(1, RoundingMode.HALF_UP)));
        }
        return products;
    }

    /** Preços e taxas vêm como texto ("59.9", "0.07"). */
    private static BigDecimal decimal(JsonNode node) {
        try {
            BigDecimal value = new BigDecimal(node.asText(""));
            return value.signum() > 0 ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static StoreException unavailable() {
        return new StoreException(Reason.UNAVAILABLE, "A Shopee não respondeu como esperado. Tente de novo em instantes.");
    }
}
