package com.grupix.offer;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/** Loja de origem da oferta. {@link #detect} sugere a loja a partir do domínio do link. */
public enum Marketplace {
    AMAZON("Amazon", List.of("amazon.com.br", "amazon.com", "amzn.to", "a.co")),
    MERCADO_LIVRE("Mercado Livre", List.of("mercadolivre.com.br", "mercadolivre.com", "mercadolibre.com", "meli.la")),
    SHOPEE("Shopee", List.of("shopee.com.br", "shp.ee", "s.shopee.com.br")),
    MAGALU("Magalu", List.of("magazineluiza.com.br", "magalu.com", "magalu.com.br", "divulgador.magalu.com")),
    ALIEXPRESS("AliExpress", List.of("aliexpress.com", "aliexpress.us", "s.click.aliexpress.com", "a.aliexpress.com")),
    SHEIN("Shein", List.of("shein.com", "shein.com.br", "onelink.shein.com")),
    AMERICANAS("Americanas", List.of("americanas.com.br")),
    CASAS_BAHIA("Casas Bahia", List.of("casasbahia.com.br")),
    KABUM("KaBuM!", List.of("kabum.com.br")),
    NETSHOES("Netshoes", List.of("netshoes.com.br")),
    OTHER("Outra loja", List.of());

    private final String label;
    private final List<String> domains;

    Marketplace(String label, List<String> domains) {
        this.label = label;
        this.domains = domains;
    }

    public String label() {
        return label;
    }

    public static Marketplace detect(String url) {
        String host;
        try {
            host = URI.create(url.strip()).getHost();
        } catch (IllegalArgumentException ex) {
            return OTHER;
        }
        if (host == null) {
            return OTHER;
        }
        host = host.toLowerCase(Locale.ROOT);
        for (Marketplace m : values()) {
            for (String d : m.domains) {
                if (host.equals(d) || host.endsWith("." + d)) {
                    return m;
                }
            }
        }
        return OTHER;
    }
}
