package com.grupix.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.store.StoreException.Reason;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Lê preço e disponibilidade na página do produto do Mercado Livre, com a sessão que a própria empresa enviou pela
 * extensão. Os cookies só vão para endereços https de mercadolivre.com.br. Se o site pedir login ou verificação, a
 * leitura para com {@link Reason#CREDENTIALS}: nada aqui tenta resolver ou contornar a verificação.
 */
@Component
public class MercadoLivreClient {

    private static final Logger log = LoggerFactory.getLogger(MercadoLivreClient.class);
    private static final int MAX_HOPS = 4;
    private static final int MAX_BYTES = 6 * 1024 * 1024;
    private static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/143.0.0.0 Safari/537.36";
    private static final Pattern VERIFICATION = Pattern.compile("account-verification|captcha", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOGIN = Pattern.compile("/login|/registration|/jms/", Pattern.CASE_INSENSITIVE);
    /** Os mesmos avisos que a extensão reconhece (page/collect.js). */
    private static final Pattern OUT = Pattern.compile(
            "esgotado|indispon[ií]vel|não disponível|sem estoque|(publicação|anúncio) (pausad|finalizad)[oa]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SHARE_LINK = Pattern.compile("^https://meli\\.la/[A-Za-z0-9_-]{4,40}/?$");
    private static final Pattern PRODUCT_ID = Pattern.compile("MLB-?(\\d{5,15})(?!\\d)");
    private static final Pattern OTHER_MEANS = Pattern.compile(
            "\\bou R\\$\\s*(\\d[\\d.]*)(?:\\s*,\\s*(\\d{2}))?\\s*em outros meios", Pattern.CASE_INSENSITIVE);
    private static final String NOTICES = ".ui-pdp-message, .andes-message, .ui-pdp-stock-information, .ui-pdp-buybox, "
            + ".ui-pdp-container__row--paused";

    private final RestClient http;
    private final ObjectMapper json;

    @Autowired
    public MercadoLivreClient(RestClient.Builder builder, ObjectMapper json) {
        this(builder.clone().requestFactory(StoreHttp.requestFactory()).build(), json);
    }

    MercadoLivreClient(RestClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    private record Page(int status, String location, String html) {
    }

    /** Produto da página {@code url}; vazio = a página não existe mais. */
    public Optional<StoreProduct> find(StoreCredentials c, String key, String url) {
        URI uri = URI.create(url);
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            if (!isStore(uri)) {
                throw unavailable("O Mercado Livre abriu um endereço inesperado.");
            }
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (VERIFICATION.matcher(path).find()) {
                throw verification("página " + path);
            }
            if (LOGIN.matcher(path).find()) {
                log.warn("Mercado Livre: sessão não aceita (página {})", path);
                throw new StoreException(Reason.CREDENTIALS, "O Mercado Livre não aceitou o login enviado: para o servidor, "
                        + "ele aparece como desconectado. Entre de novo no site e envie o login outra vez pela extensão.");
            }
            Page page = get(uri, c.secret());
            if (page.status() >= 300 && page.status() < 400 && page.location() != null) {
                try {
                    uri = uri.resolve(page.location());
                } catch (IllegalArgumentException ex) {
                    throw unavailable("O Mercado Livre abriu um endereço inesperado.");
                }
                continue;
            }
            switch (page.status()) {
                case 200 -> {
                    return Optional.of(read(page.html(), key, uri));
                }
                case 404, 410 -> {
                    return Optional.empty();
                }
                case 401, 403 -> throw verification("HTTP " + page.status());
                case 429 -> throw new StoreException(Reason.THROTTLED,
                        "O Mercado Livre limitou as consultas. Aguarde um pouco e tente de novo.");
                default -> {
                    log.warn("Mercado Livre: HTTP {}", page.status());
                    throw unavailable("O Mercado Livre não respondeu como esperado. Tente de novo em instantes.");
                }
            }
        }
        throw unavailable("O Mercado Livre redirecionou vezes demais.");
    }

    static boolean isShareLink(String link) {
        return link != null && SHARE_LINK.matcher(link.strip()).matches();
    }

    /**
     * Produto em destaque na página pública que o cliente vê ao abrir um link de afiliado (meli.la). Sem login.
     *
     * @param key produto esperado; {@code null} aceita o que o link mostrar
     */
    public StoreProduct findByLink(String link, String key) {
        if (!isShareLink(link)) {
            throw unavailable("Este não é um link curto do Mercado Livre.");
        }
        URI uri = URI.create(link.strip());
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (hop > 0 && !isStore(uri)) {
                throw unavailable("O link do Mercado Livre abriu um endereço inesperado.");
            }
            if (VERIFICATION.matcher(path).find() || LOGIN.matcher(path).find()) {
                log.warn("Mercado Livre: link levou a {}", path);
                throw unavailable("O Mercado Livre não mostrou o produto deste link ao servidor.");
            }
            Page page = get(uri, null);
            if (page.status() >= 300 && page.status() < 400 && page.location() != null) {
                try {
                    uri = uri.resolve(page.location());
                } catch (IllegalArgumentException ex) {
                    throw unavailable("O link do Mercado Livre abriu um endereço inesperado.");
                }
                continue;
            }
            if (page.status() == 429) {
                throw new StoreException(Reason.THROTTLED,
                        "O Mercado Livre limitou as consultas. Aguarde um pouco e tente de novo.");
            }
            if (page.status() != 200) {
                log.warn("Mercado Livre: link com HTTP {}", page.status());
                throw unavailable("O Mercado Livre não respondeu como esperado. Tente de novo em instantes.");
            }
            return readCard(page.html(), key, uri);
        }
        throw unavailable("O Mercado Livre redirecionou vezes demais.");
    }

    private static StoreProduct readCard(String html, String key, URI uri) {
        Document page = Jsoup.parse(html, uri.toString());
        Element card = page.selectFirst(".rl-card-featured .poly-card");
        Element heading = card == null ? null : card.selectFirst(".poly-component__title");
        if (heading == null || heading.text().isBlank()) {
            throw unavailable("O link do Mercado Livre não mostra um produto. Gere o link de afiliado de novo.");
        }
        String title = heading.text().strip();
        String pageUrl = null;
        String found = null;
        boolean same = key == null;
        for (Element a : card.select("a[href]")) {
            String href = a.absUrl("href");
            Matcher id = PRODUCT_ID.matcher(href.replaceAll("[?#].*$", ""));
            if (!id.find()) {
                continue;
            }
            if (pageUrl == null) {
                pageUrl = href.replaceAll("[?#].*$", "");
                found = "MERCADO_LIVRE:MLB" + id.group(1);
            }
            // O link do catálogo traz o anúncio escolhido em parâmetros (item_id): também identifica o produto.
            same = same || Pattern.compile("MLB-?" + key.substring(key.indexOf("MLB") + 3) + "(?!\\d)").matcher(href).find();
        }
        String text = card.text().replace(heading.text(), " ");
        boolean available = !OUT.matcher(text).find();
        if (available && !same) {
            throw unavailable("O link do Mercado Livre mostra outro produto. Confira a oferta.");
        }
        BigDecimal price = amount(card.selectFirst(".poly-price__current .andes-money-amount"));
        // "R$ 485,64 no Pix ou R$ 511,20 em outros meios": divulgar o preço que vale para qualquer pagamento.
        Matcher other = OTHER_MEANS.matcher(text);
        if (price != null && other.find()) {
            BigDecimal full = positive(other.group(1).replace(".", "") + "."
                    + (other.group(2) == null ? "00" : other.group(2)));
            price = full == null ? price : full;
        }
        BigDecimal original = amount(card.selectFirst(".andes-money-amount--previous"));
        if (original != null && (price == null || original.compareTo(price) <= 0)) {
            original = null;
        }
        Element image = page.selectFirst("meta[property=og:image]");
        return new StoreProduct(key == null ? found : key, title, price, original, null, null, available,
                image == null || image.attr("content").isBlank() ? null : image.attr("content"), pageUrl, null, null, null);
    }

    private Page get(URI uri, String cookies) {
        try {
            return http.get().uri(uri)
                    .headers(h -> {
                        if (cookies != null) {
                            h.set("Cookie", cookies);
                        }
                    })
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "pt-BR,pt;q=0.9")
                    .exchange((request, response) -> new Page(response.getStatusCode().value(),
                            response.getHeaders().getFirst("Location"),
                            new String(response.getBody().readNBytes(MAX_BYTES), StandardCharsets.UTF_8)));
        } catch (RestClientException ex) {
            log.warn("Mercado Livre: {}", ex.getClass().getSimpleName());
            throw unavailable("O Mercado Livre não respondeu. Tente de novo em instantes.");
        }
    }

    private StoreProduct read(String html, String key, URI uri) {
        Document page = Jsoup.parse(html, uri.toString());
        // O anúncio pode ter acabado e levar a outro: nunca usar o preço de outro produto.
        String id = key.substring(key.indexOf("MLB") + 3);
        if (!Pattern.compile("MLB-?" + id + "(?!\\d)", Pattern.CASE_INSENSITIVE).matcher(uri.getPath()).find()) {
            throw unavailable("O Mercado Livre abriu outro produto (o anúncio pode ter acabado). Confira a oferta.");
        }
        Element heading = page.selectFirst(".ui-pdp-title");
        if (heading == null || heading.text().isBlank()) {
            // Só sem o produto: uma página normal também pode carregar o reCAPTCHA de algum formulário.
            if (page.selectFirst("form[action*=captcha], #captcha, .g-recaptcha") != null) {
                throw verification("captcha na página");
            }
            throw unavailable("A página do Mercado Livre não mostrou o produto.");
        }
        BigDecimal price = amount(page.selectFirst(
                ".ui-pdp-price__second-line .andes-money-amount:not(.andes-money-amount--previous)"));
        boolean available = true;
        if (price == null) {
            JsonNode offer = structuredOffer(page);
            available = page.select(NOTICES).stream().noneMatch(n -> OUT.matcher(start(n.text())).find())
                    && !offer.path("availability").asText("").endsWith("OutOfStock");
            if (available) {
                price = structuredPrice(offer);
            }
        }
        BigDecimal original = amount(page.selectFirst(".ui-pdp-price__original-value.andes-money-amount, "
                + ".ui-pdp-price__original-value .andes-money-amount, "
                + ".ui-pdp-price__main-container .andes-money-amount--previous"));
        if (original != null && (price == null || original.compareTo(price) <= 0)) {
            original = null;
        }
        String link = uri.toString();
        return new StoreProduct(key, heading.text().strip(), price, original, null, null, available, null, link, link,
                null, null);
    }

    private static String start(String text) {
        return text.substring(0, Math.min(200, text.length()));
    }

    /** "1.299" e "90" ficam em elementos separados. */
    private static BigDecimal amount(Element node) {
        Element fraction = node == null ? null : node.selectFirst(".andes-money-amount__fraction");
        if (fraction == null) {
            return null;
        }
        String whole = fraction.text().replaceAll("\\D", "");
        Element decimals = node.selectFirst(".andes-money-amount__cents");
        String cents = decimals == null || decimals.text().isBlank() ? "00" : decimals.text().strip();
        return whole.isEmpty() || whole.length() > 9 || !cents.matches("\\d{2}") ? null : positive(whole + "." + cents);
    }

    private static BigDecimal structuredPrice(JsonNode offer) {
        return "BRL".equals(offer.path("priceCurrency").asText("")) ? positive(offer.path("price").asText("")) : null;
    }

    private static BigDecimal positive(String value) {
        try {
            BigDecimal price = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
            return price.signum() > 0 ? price : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** {@code offers} do Product em JSON-LD, usado quando o preço não está no HTML. */
    private JsonNode structuredOffer(Document page) {
        for (Element script : page.select("script[type=application/ld+json]")) {
            try {
                JsonNode root = json.readTree(script.data());
                for (JsonNode node : root.isArray() ? root : root.has("@graph") ? root.get("@graph") : json.createArrayNode().add(root)) {
                    if ("Product".equals(node.path("@type").asText())) {
                        JsonNode offers = node.path("offers");
                        return offers.isArray() ? offers.path(0) : offers;
                    }
                }
            } catch (JsonProcessingException ex) {
                // bloco malformado: tenta o próximo
            }
        }
        return json.createObjectNode();
    }

    /** Os cookies valem como login: só saem para o próprio site, por https. */
    private static boolean isStore(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1 && uri.getUserInfo() == null
                && (host.equals("mercadolivre.com.br") || host.endsWith(".mercadolivre.com.br"));
    }

    /** {@code where} vai só para o log: caminho ou status, nunca cookies nem parâmetros. */
    private static StoreException verification(String where) {
        log.warn("Mercado Livre: verificação pedida ({})", where);
        return new StoreException(Reason.CREDENTIALS, "O Mercado Livre pediu uma verificação de segurança ao servidor do "
                + "Grupromo e não mostrou o produto. A conferência automática por aqui fica parada; pela extensão, continua.");
    }

    private static StoreException unavailable(String message) {
        return new StoreException(Reason.UNAVAILABLE, message);
    }
}
