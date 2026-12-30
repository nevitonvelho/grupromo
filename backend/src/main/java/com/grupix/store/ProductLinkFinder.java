package com.grupix.store;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Encontra links de produtos da Shopee e do Mercado Livre num texto. */
public final class ProductLinkFinder {

    private static final int MAX_LINKS = 3;
    private static final int MAX_LENGTH = 1000;
    private static final Pattern STORES = Pattern.compile(
            "\\bhttps?://(?:s\\.shopee\\.com\\.br|shopee\\.com\\.br|br\\.shp\\.ee|shp\\.ee|shope\\.ee|meli\\.la"
            + "|(?:www\\.|produto\\.)?mercadolivre\\.com\\.br)/[^\\s<>\"*_~`]+",
            Pattern.CASE_INSENSITIVE);

    private ProductLinkFinder() {
    }

    public static List<String> find(String text) {
        Set<String> links = new LinkedHashSet<>();
        Matcher m = STORES.matcher(text);
        while (links.size() < MAX_LINKS && m.find()) {
            String link = m.group().replaceAll("[.,;:!?)\\]}]+$", "").replaceFirst("(?i)^http://", "https://");
            if (link.length() <= MAX_LENGTH) {
                links.add(link);
            }
        }
        return new ArrayList<>(links);
    }
}
