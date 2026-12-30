package com.grupix.template;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Monta o texto da publicação a partir de um modelo com variáveis ({@code {titulo}}, ...).
 *
 * <p>Regra: uma linha que usa uma variável sem valor (ex.: {@code {cupom}} numa oferta sem cupom)
 * é omitida inteira, para não publicar "Cupom: " vazio. Linhas em branco repetidas são reduzidas.
 */
public final class MessageRenderer {

    /** Variáveis disponíveis, na ordem exibida ao cliente. */
    public static final List<String> VARIABLES = List.of(
            "titulo", "descricao", "preco_original", "preco_promocional", "desconto", "cupom", "link",
            "marketplace", "categoria", "compra_minima", "validade");

    /** Limite de legenda de imagem no WhatsApp; sem imagem, o limite de texto é 4096. */
    public static final int CAPTION_LIMIT = 1024;
    public static final int TEXT_LIMIT = 4096;

    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z_]+)}");

    private static final DateTimeFormatter VALIDITY = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm")
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private MessageRenderer() {
    }

    /** Dados da oferta usados no texto. Campos opcionais podem ser {@code null}. */
    public record OfferData(String title, String description, BigDecimal originalPrice, BigDecimal promoPrice,
                            Integer discountPercent, String coupon, String link, String marketplace,
                            String category, BigDecimal minPurchase, Instant validUntil) {

        public OfferData(String title, String description, BigDecimal originalPrice, BigDecimal promoPrice,
                         Integer discountPercent, String coupon, String link, String marketplace, String category) {
            this(title, description, originalPrice, promoPrice, discountPercent, coupon, link, marketplace, category,
                    null, null);
        }

        Map<String, String> values() {
            Map<String, String> v = new LinkedHashMap<>();
            v.put("titulo", title);
            v.put("descricao", description);
            v.put("preco_original", price(originalPrice));
            v.put("preco_promocional", price(promoPrice));
            v.put("desconto", discountPercent == null ? null : discountPercent.toString());
            v.put("cupom", coupon);
            v.put("link", link);
            v.put("marketplace", marketplace);
            v.put("categoria", category);
            v.put("compra_minima", price(minPurchase));
            v.put("validade", validUntil == null ? null : VALIDITY.format(validUntil));
            return v;
        }
    }

    public static String render(String template, OfferData offer) {
        Map<String, String> values = offer.values();
        StringBuilder out = new StringBuilder();
        for (String line : template.replace("\r\n", "\n").split("\n", -1)) {
            Matcher m = VARIABLE.matcher(line);
            StringBuilder rendered = new StringBuilder();
            boolean missing = false;
            while (m.find()) {
                String name = m.group(1);
                if (!values.containsKey(name)) {
                    m.appendReplacement(rendered, Matcher.quoteReplacement(m.group()));
                    continue;
                }
                String value = values.get(name);
                if (value == null || value.isBlank()) {
                    missing = true;
                    break;
                }
                m.appendReplacement(rendered, Matcher.quoteReplacement(value.strip()));
            }
            if (missing) {
                continue;
            }
            m.appendTail(rendered);
            out.append(rendered).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    /** Variáveis usadas no modelo que não existem (provável erro de digitação). */
    public static Set<String> unknownVariables(String template) {
        Set<String> unknown = new TreeSet<>();
        Matcher m = VARIABLE.matcher(template);
        while (m.find()) {
            if (!VARIABLES.contains(m.group(1))) {
                unknown.add(m.group(1));
            }
        }
        return unknown;
    }

    /** 1299.9 → "1.299,90". */
    static String price(BigDecimal value) {
        if (value == null) {
            return null;
        }
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.of("pt", "BR")));
        return format.format(value);
    }
}
