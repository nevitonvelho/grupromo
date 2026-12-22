package com.grupix.offer;

import com.grupix.shared.error.BusinessException;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * Produto de origem de uma oferta: chave estável por loja e página do produto. O servidor só guarda
 * (nunca acessa) a página; quem a abre para conferir o preço é a extensão, no navegador do usuário.
 */
public record ProductSource(String key, String url) {

    private static final Pattern KEY = Pattern.compile(
            "^(AMAZON:[A-Z0-9]{10}|MERCADO_LIVRE:MLB\\d{5,15}|SHOPEE:\\d{1,15}:\\d{1,20})$");

    /** Valida chave e página (https, domínio da mesma loja); {@code null} se nenhum dos dois veio. */
    public static ProductSource of(String key, String url) {
        if ((key == null || key.isBlank()) && (url == null || url.isBlank())) {
            return null;
        }
        if (key == null || url == null || !KEY.matcher(key.strip()).matches()) {
            throw invalid();
        }
        String store = key.strip().substring(0, key.strip().indexOf(':'));
        try {
            URI uri = new URI(url.strip());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String domain = switch (store) {
                case "AMAZON" -> "amazon.com.br";
                case "MERCADO_LIVRE" -> "mercadolivre.com.br";
                default -> "shopee.com.br";
            };
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getPort() != -1
                    || !(host.equals(domain) || host.endsWith("." + domain)) || url.length() > 2048) {
                throw invalid();
            }
        } catch (java.net.URISyntaxException ex) {
            throw invalid();
        }
        return new ProductSource(key.strip(), url.strip());
    }

    private static BusinessException invalid() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-source",
                "Produto de origem inválido: use a página do produto na Amazon, Mercado Livre ou Shopee.");
    }
}
