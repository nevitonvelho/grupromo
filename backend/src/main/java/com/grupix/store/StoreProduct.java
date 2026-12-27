package com.grupix.store;

import java.math.BigDecimal;

/**
 * Produto de uma loja, no formato comum do Grupromo.
 *
 * @param key               chave do produto (ver {@link com.grupix.offer.ProductSource})
 * @param price             preço atual; {@code null} se a loja não informa
 * @param originalPrice     preço "de" informado pela loja; {@code null} se ela não informa (nunca é estimado)
 * @param discountPercent   desconto informado pela loja
 * @param priceNote         ressalva sobre o preço (ex.: exclusivo para Prime)
 * @param pageUrl           página do produto, sem afiliado
 * @param affiliateUrl      link com a comissão da empresa
 * @param commissionPercent comissão estimada, quando a loja informa
 */
public record StoreProduct(String key, String title, BigDecimal price, BigDecimal originalPrice,
                           Integer discountPercent, String priceNote, boolean available, String imageUrl,
                           String pageUrl, String affiliateUrl, String seller, BigDecimal commissionPercent) {
}
