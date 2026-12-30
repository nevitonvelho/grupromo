package com.grupix.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.grupix.store.StoreException.Reason;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Mercado Livre sem API: lê a página pública dos links de afiliado (sem login) e gera o link da empresa com a sessão que
 * ela própria enviou pela extensão. Os cookies só vão para {@link #LINKS_API}. Se o site pedir login ou verificação, para
 * com {@link Reason#CREDENTIALS}: nada aqui tenta resolver ou contornar a verificação.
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
    static final String LINKS_API = "https://www.mercadolivre.com.br/affiliate-program/api/v2/stripe/user/links";
    private static final Pattern CSRF_COOKIE = Pattern.compile("(?:^|; )_csrf=([^;]+)");
    private static final Pattern TAG = Pattern.compile("[?&]matt_word=([A-Za-z0-9_-]{1,60})(?:&|$)");
    /** Os mesmos avisos que a extensão reconhece (page/collect.js). */
    private static final Pattern OUT = Pattern.compile(
            "esgotado|indispon[ií]vel|não disponível|sem estoque|(publicação|anúncio) (pausad|finalizad)[oa]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SHARE_LINK = Pattern.compile("^https://meli\\.la/[A-Za-z0-9_-]{4,40}/?$");
    private static final Pattern PRODUCT_ID = Pattern.compile("MLB-?(\\d{5,15})(?!\\d)");
    private static final Pattern OTHER_MEANS = Pattern.compile(
            "\\bou R\\$\\s*(\\d[\\d.]*)(?:\\s*,\\s*(\\d{2}))?\\s*em outros meios", Pattern.CASE_INSENSITIVE);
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

    /** Link de afiliado da empresa para a página {@code pageUrl}, pelo mesmo pedido da barra de afiliados do site. */
    public String createLink(StoreCredentials c, String pageUrl) {
        Matcher csrf = CSRF_COOKIE.matcher(c.secret());
        if (!csrf.find()) {
            throw new StoreException(Reason.CREDENTIALS, "O login enviado está incompleto. Abra o Mercado Livre, confira se "
                    + "a sua conta está conectada e envie de novo pela extensão.");
        }
        Page answer;
        try {
            answer = http.post().uri(LINKS_API)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Cookie", c.secret())
                    .header("x-csrf-token", csrf.group(1))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .header("Origin", "https://www.mercadolivre.com.br")
                    .header("Referer", pageUrl)
                    .body(Map.of("url", pageUrl, "tag", c.partnerTag()))
                    .exchange((request, response) -> new Page(response.getStatusCode().value(),
                            response.getHeaders().getFirst("Location"),
                            new String(response.getBody().readNBytes(MAX_BYTES), StandardCharsets.UTF_8)));
        } catch (RestClientException ex) {
            log.warn("Mercado Livre (gerar link): {}", ex.getClass().getSimpleName());
            throw unavailable("O Mercado Livre não respondeu. Tente de novo em instantes.");
        }
        String link = answer.status() >= 200 && answer.status() < 300 ? shortUrl(answer.html()) : null;
        if (link != null) {
            return link;
        }
        // Só o status e o caminho: a resposta pode trazer dados da conta.
        String path = answer.location() == null ? "" : answer.location().replaceAll("^https?://[^/]+|[?#].*$", "");
        log.warn("Mercado Livre (gerar link): HTTP {} {}", answer.status(), path);
        if (answer.status() == 429) {
            throw new StoreException(Reason.THROTTLED, "O Mercado Livre limitou os pedidos. Aguarde um pouco e tente de novo.");
        }
        if (VERIFICATION.matcher(path).find()) {
            throw new StoreException(Reason.CREDENTIALS, "O Mercado Livre pediu uma verificação de segurança ao servidor do "
                    + "Grupromo e não gerou o link.");
        }
        if (answer.status() == 401 || answer.status() == 403 || answer.status() >= 300 && answer.status() < 400) {
            throw new StoreException(Reason.CREDENTIALS, "O Mercado Livre não aceitou o login enviado para gerar o seu link "
                    + "(HTTP " + answer.status() + ").");
        }
        throw unavailable("O Mercado Livre não gerou o link (HTTP " + answer.status() + ").");
    }

    private String shortUrl(String body) {
        try {
            String link = json.readTree(body).path("short_url").asText("");
            return isShareLink(link) ? link : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    /** Etiqueta de afiliado de quem gerou o link curto. */
    public Optional<String> tagOf(String link) {
        if (!isShareLink(link)) {
            return Optional.empty();
        }
        String location = get(URI.create(link.strip())).location();
        Matcher tag = TAG.matcher(location == null ? "" : location);
        return tag.find() ? Optional.of(tag.group(1)) : Optional.empty();
    }

    static boolean isShareLink(String link) {
        return link != null && SHARE_LINK.matcher(link.strip()).matches();
    }

    /** Página de produto em endereço completo do site (sem parâmetros), se for uma. */
    static Optional<String> productPage(String link) {
        try {
            String clean = link.strip().replaceAll("[?#].*$", "");
            return isStore(URI.create(clean)) && !clean.contains("/social/") && PRODUCT_ID.matcher(clean).find()
                    ? Optional.of(clean) : Optional.empty();
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    static Optional<String> keyOf(String productPage) {
        Matcher id = PRODUCT_ID.matcher(productPage);
        return id.find() ? Optional.of("MERCADO_LIVRE:MLB" + id.group(1)) : Optional.empty();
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
            Page page = get(uri);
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
            if (pageUrl == null && isStore(URI.create(href.replaceAll("[?#].*$", "")))) {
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

    private Page get(URI uri) {
        try {
            return http.get().uri(uri)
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

    private static BigDecimal positive(String value) {
        try {
            BigDecimal price = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
            return price.signum() > 0 ? price : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Só seguimos redirecionamentos para o próprio site, por https. */
    private static boolean isStore(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1 && uri.getUserInfo() == null
                && (host.equals("mercadolivre.com.br") || host.endsWith(".mercadolivre.com.br"));
    }

    private static StoreException unavailable(String message) {
        return new StoreException(Reason.UNAVAILABLE, message);
    }
}
