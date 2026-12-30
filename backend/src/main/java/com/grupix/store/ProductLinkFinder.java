package com.grupix.store;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Encontra links de produtos das lojas num texto. Por enquanto só Shopee, que gera o link da empresa pela API. */
public final class ProductLinkFinder {

    private static final int MAX_LINKS = 3;
    private static final int MAX_LENGTH = 1000;
    private static final Pattern SHOPEE = Pattern.compile(
            "\\bhttps?://(?:s\\.shopee\\.com\\.br|shopee\\.com\\.br|br\\.shp\\.ee|shp\\.ee|shope\\.ee)/[^\\s<>\"*_~`]+",
            Pattern.CASE_INSENSITIVE);

    private ProductLinkFinder() {
    }

    public static List<String> find(String text) {
        Set<String> links = new LinkedHashSet<>();
        Matcher m = SHOPEE.matcher(text);
        while (links.size() < MAX_LINKS && m.find()) {
            String link = m.group().replaceAll("[.,;:!?)\\]}]+$", "").replaceFirst("(?i)^http://", "https://");
            if (link.length() <= MAX_LENGTH) {
                links.add(link);
            }
        }
        return new ArrayList<>(links);
    }
}
