package com.grupix.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.shared.crypto.Tokens;
import com.grupix.store.StoreException.Reason;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Amazon Creators API (substituta da PA-API 5), sempre na loja brasileira.
 *
 * <p>OAuth 2.0 client credentials: o token vale 1 h e fica em memória, por credencial. A versão da
 * credencial define onde o token é pedido (3.x: Login with Amazon; 2.x: Cognito).
 */
@Component
public class AmazonCreatorsClient implements StoreClient {

    private static final Logger log = LoggerFactory.getLogger(AmazonCreatorsClient.class);
    static final String API = "https://creatorsapi.amazon/catalog/v1/";
    static final String MARKETPLACE = "www.amazon.com.br";
    static final int PAGE_SIZE = 10;
    static final int MAX_PAGE = 10;
    private static final int MAX_TOKENS = 1000;

    static final Map<String, String> TOKEN_ENDPOINTS = Map.of(
            "2.1", "https://creatorsapi.auth.us-east-1.amazoncognito.com/oauth2/token",
            "2.2", "https://creatorsapi.auth.eu-south-2.amazoncognito.com/oauth2/token",
            "2.3", "https://creatorsapi.auth.us-west-2.amazoncognito.com/oauth2/token",
            "3.1", "https://api.amazon.com/auth/o2/token",
            "3.2", "https://api.amazon.co.uk/auth/o2/token",
            "3.3", "https://api.amazon.co.jp/auth/o2/token");

    private static final List<String> RESOURCES = List.of(
            "itemInfo.title", "images.primary.large", "offersV2.listings.price", "offersV2.listings.availability",
            "offersV2.listings.dealDetails", "offersV2.listings.isBuyBoxWinner", "offersV2.listings.merchantInfo",
            "offersV2.listings.type");
    private static final Set<String> UNAVAILABLE = Set.of("OUT_OF_STOCK", "UNAVAILABLE", "AVAILABLE_DATE");

    private record Token(String value, Instant expiresAt) {
    }

    private final RestClient http;
    private final ObjectMapper json;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();

    @Autowired
    public AmazonCreatorsClient(RestClient.Builder builder, ObjectMapper json) {
        this(builder.clone().requestFactory(StoreHttp.requestFactory()).build(), json);
    }

    AmazonCreatorsClient(RestClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    @Override
    public void verify(StoreCredentials c) {
        tokens.remove(cacheKey(c));
        Map<String, Object> body = request(c);
        body.put("keywords", "livro");
        body.put("itemCount", 1);
        body.put("resources", List.of("itemInfo.title"));
        call(c, "searchItems", body);
    }

    @Override
    public StorePage search(StoreCredentials c, String keywords, int page) {
        Map<String, Object> body = request(c);
        body.put("keywords", keywords);
        body.put("itemCount", PAGE_SIZE);
        body.put("itemPage", page);
        body.put("resources", RESOURCES);
        JsonNode result = call(c, "searchItems", body).path("searchResult");
        List<StoreProduct> items = products(result.path("items"));
        boolean hasNext = page < MAX_PAGE && result.path("totalResultCount").asLong(0) > (long) page * PAGE_SIZE;
        return new StorePage(items, page, hasNext);
    }

    @Override
    public Optional<StoreProduct> find(StoreCredentials c, String key) {
        Map<String, Object> body = request(c);
        body.put("itemIds", List.of(key.substring(key.indexOf(':') + 1)));
        body.put("itemIdType", "ASIN");
        body.put("resources", RESOURCES);
        return products(call(c, "getItems", body).path("itemsResult").path("items")).stream()
                .filter(p -> p.key().equals(key)).findFirst();
    }

    private static Map<String, Object> request(StoreCredentials c) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("marketplace", MARKETPLACE);
        body.put("partnerTag", c.partnerTag());
        return body;
    }

    private JsonNode call(StoreCredentials c, String operation, Map<String, Object> body) {
        for (int attempt = 1; ; attempt++) {
            String token = token(c);
            try {
                JsonNode response = http.post().uri(API + operation)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-marketplace", MARKETPLACE)
                        .header("Authorization", "Bearer " + token
                                + (c.version().startsWith("2.") ? ", Version " + c.version() : ""))
                        .body(body).retrieve().body(JsonNode.class);
                if (response == null) {
                    throw unavailable();
                }
                return response;
            } catch (RestClientResponseException ex) {
                JsonNode error = parse(ex);
                String reason = error.path("reason").asText("");
                int status = ex.getStatusCode().value();
                if (status == 401) {
                    tokens.remove(cacheKey(c));
                    if (attempt == 1) {
                        continue; // token vencido ou revogado: tenta uma vez com um novo
                    }
                }
                if (status == 404) {
                    return json.createObjectNode(); // nada encontrado
                }
                log.warn("Amazon {}: HTTP {} {}", operation, status, reason);
                throw translate(status, reason);
            } catch (RestClientException ex) {
                log.warn("Amazon {}: {}", operation, ex.getClass().getSimpleName());
                throw unavailable();
            }
        }
    }

    private static StoreException translate(int status, String reason) {
        return switch (reason) {
            case "AssociateNotEligible" -> new StoreException(Reason.CREDENTIALS,
                    "A Amazon ainda não liberou a API para esta conta: ela exige 10 vendas qualificadas nos últimos 30 dias.");
            case "InvalidPartnerTag", "InvalidAssociate" -> new StoreException(Reason.CREDENTIALS,
                    "A tag de associado não pertence à conta dessas credenciais na Amazon Brasil.");
            default -> switch (status) {
                case 401, 403 -> new StoreException(Reason.CREDENTIALS,
                        "A Amazon recusou as credenciais. Confira o Credential ID, o Secret e a versão.");
                case 429 -> new StoreException(Reason.THROTTLED,
                        "A Amazon limitou as consultas desta conta. Aguarde um pouco e tente de novo.");
                default -> unavailable();
            };
        };
    }

    private String token(StoreCredentials c) {
        String cacheKey = cacheKey(c);
        Token cached = tokens.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.value();
        }
        String endpoint = TOKEN_ENDPOINTS.get(c.version());
        if (endpoint == null) {
            throw new StoreException(Reason.CREDENTIALS, "Versão de credencial da Amazon desconhecida.");
        }
        JsonNode response;
        try {
            RestClient.RequestBodySpec request = http.post().uri(endpoint);
            if (c.version().startsWith("2.")) {
                LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("grant_type", "client_credentials");
                form.add("client_id", c.id());
                form.add("client_secret", c.secret());
                form.add("scope", "creatorsapi/default");
                request.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form);
            } else {
                request.contentType(MediaType.APPLICATION_JSON).body(Map.of("grant_type", "client_credentials",
                        "client_id", c.id(), "client_secret", c.secret(), "scope", "creatorsapi::default"));
            }
            response = request.retrieve().body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            log.warn("Amazon token: HTTP {}", status);
            if (status == 429) {
                throw translate(429, "");
            }
            throw ex.getStatusCode().is4xxClientError() ? translate(401, "") : unavailable();
        } catch (RestClientException ex) {
            log.warn("Amazon token: {}", ex.getClass().getSimpleName());
            throw unavailable();
        }
        String value = response == null ? null : text(response.path("access_token"));
        if (value == null) {
            throw unavailable();
        }
        Instant now = Instant.now();
        if (tokens.size() >= MAX_TOKENS) {
            tokens.values().removeIf(t -> t.expiresAt().isBefore(now));
            if (tokens.size() >= MAX_TOKENS) {
                tokens.clear();
            }
        }
        tokens.put(cacheKey, new Token(value, now.plusSeconds(Math.max(0, response.path("expires_in").asLong(3600) - 60))));
        return value;
    }

    /** Muda com qualquer dado da credencial, sem deixar o segredo como chave em memória. */
    private static String cacheKey(StoreCredentials c) {
        return Tokens.sha256Hex(c.version() + "\n" + c.id() + "\n" + c.secret());
    }

    private static List<StoreProduct> products(JsonNode items) {
        List<StoreProduct> products = new ArrayList<>();
        for (JsonNode item : items) {
            StoreProduct p = product(item);
            if (p != null) {
                products.add(p);
            }
        }
        return products;
    }

    private static StoreProduct product(JsonNode item) {
        String asin = text(item.path("asin"));
        String title = text(item.path("itemInfo").path("title").path("displayValue"));
        String link = text(item.path("detailPageURL"));
        if (asin == null || title == null || link == null) {
            return null;
        }
        JsonNode listing = listing(item.path("offersV2").path("listings"));
        BigDecimal price = brl(listing.path("price").path("money"));
        BigDecimal original = brl(listing.path("price").path("savingBasis").path("money"));
        if (price == null || original == null || original.compareTo(price) <= 0) {
            original = null;
        }
        JsonNode percent = listing.path("price").path("savings").path("percentage");
        boolean available = !listing.isMissingNode()
                && !UNAVAILABLE.contains(listing.path("availability").path("type").asText(""));
        String access = listing.path("dealDetails").path("accessType").asText("");
        return new StoreProduct("AMAZON:" + asin, title, price, original,
                original != null && percent.isNumber() ? Integer.valueOf(percent.asInt()) : null,
                access.startsWith("PRIME") ? "Preço exclusivo para Prime" : null,
                available, text(item.path("images").path("primary").path("large").path("url")),
                "https://www.amazon.com.br/dp/" + asin, link,
                text(listing.path("merchantInfo").path("name")), null);
    }

    /** A oferta em destaque na página; "Programe e Poupe" fica de fora por ter preço condicionado a assinatura. */
    private static JsonNode listing(JsonNode listings) {
        JsonNode first = null;
        for (JsonNode l : listings) {
            if ("SUBSCRIBE_AND_SAVE".equals(l.path("type").asText())) {
                continue;
            }
            if (l.path("isBuyBoxWinner").asBoolean(false)) {
                return l;
            }
            first = first == null ? l : first;
        }
        return first == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : first;
    }

    private static BigDecimal brl(JsonNode money) {
        JsonNode amount = money.path("amount");
        if (!amount.isNumber() || !"BRL".equals(money.path("currency").asText("BRL")) || amount.decimalValue().signum() <= 0) {
            return null;
        }
        return amount.decimalValue().setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private JsonNode parse(RestClientResponseException ex) {
        try {
            JsonNode node = json.readTree(ex.getResponseBodyAsByteArray());
            return node == null ? json.createObjectNode() : node;
        } catch (java.io.IOException e) {
            return json.createObjectNode();
        }
    }

    private static String text(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank() ? node.asText().strip() : null;
    }

    private static StoreException unavailable() {
        return new StoreException(Reason.UNAVAILABLE, "A Amazon não respondeu como esperado. Tente de novo em instantes.");
    }
}
