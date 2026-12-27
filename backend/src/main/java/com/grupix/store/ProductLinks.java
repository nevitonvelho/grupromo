package com.grupix.store;

import com.grupix.offer.Marketplace;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reconhece o produto num link colado na busca. Só lê o texto: o servidor nunca abre o link. */
final class ProductLinks {

    private static final Pattern ASIN = Pattern.compile("/(?:dp|gp/product|gp/aw/d)/([A-Za-z0-9]{10})(?:/|$)");
    private static final Pattern SHOPEE_PATH = Pattern.compile("^/[^/]+/(\\d{1,15})/(\\d{1,18})/?$");
    private static final Pattern SHOPEE_SLUG = Pattern.compile("-i\\.(\\d{1,15})\\.(\\d{1,18})/?$");

    private ProductLinks() {
    }

    static boolean isLink(String text) {
        return text.regionMatches(true, 0, "https://", 0, 8) || text.regionMatches(true, 0, "http://", 0, 7);
    }

    /** Chave do produto, ou vazio se o link não é a página completa de um produto da loja. */
    static Optional<String> key(Marketplace store, String link) {
        String host;
        String path;
        try {
            URI uri = URI.create(link.strip().replaceAll("[?#].*$", "")
                    .replace("|", "%7C").replace("[", "%5B").replace("]", "%5D"));
            host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            path = uri.getPath() == null ? "" : uri.getPath();
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        if (store == Marketplace.AMAZON && isHost(host, "amazon.com.br")) {
            Matcher m = ASIN.matcher(path);
            return m.find() ? Optional.of("AMAZON:" + m.group(1).toUpperCase(Locale.ROOT)) : Optional.empty();
        }
        if (store == Marketplace.SHOPEE && isHost(host, "shopee.com.br")) {
            for (Pattern p : new Pattern[] {SHOPEE_PATH, SHOPEE_SLUG}) {
                Matcher m = p.matcher(path);
                if (m.find()) {
                    return Optional.of("SHOPEE:" + m.group(1) + ":" + m.group(2));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isHost(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
}
