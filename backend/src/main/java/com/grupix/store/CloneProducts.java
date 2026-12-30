package com.grupix.store;

import com.grupix.media.ImageProcessor;
import com.grupix.media.ImageProcessor.ProcessedImage;
import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferStatus;
import com.grupix.shared.error.BusinessException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Produtos clonados: tudo vem da loja a cada uso, com o link da empresa; nada é gravado (nem a foto). */
@Service
public class CloneProducts {

    private static final Logger log = LoggerFactory.getLogger(CloneProducts.class);

    private final StoreIntegrationService stores;
    private final ShopeeAffiliateClient shopee;
    private final StoreImageDownloader images;
    private final ImageProcessor processor;

    public CloneProducts(StoreIntegrationService stores, ShopeeAffiliateClient shopee, StoreImageDownloader images,
                         ImageProcessor processor) {
        this.stores = stores;
        this.shopee = shopee;
        this.images = images;
        this.processor = processor;
    }

    /** {@code offer} só existe em memória; {@code image} é nula se a loja não entregou a foto. */
    public record CloneProduct(Offer offer, ProcessedImage image) {
    }

    /** Produto por trás do link de outra pessoa; vazio se o link não leva a um produto. */
    public Optional<String> key(String link) {
        try {
            return shopee.resolve(link);
        } catch (StoreException ex) {
            throw StoreIntegrationService.translate(ex);
        }
    }

    /** Título, se o produto está à venda e participa do programa de afiliados. */
    public Optional<String> title(UUID tenantId, String key) {
        return find(tenantId, key).map(p -> StoreIntegrationService.shorten(p.title()));
    }

    /** Dados do momento para o envio; vazio = não está mais à venda. */
    public Optional<CloneProduct> load(UUID tenantId, String key) {
        return find(tenantId, key).map(p -> {
            Offer offer = new Offer(tenantId, null);
            offer.update(StoreIntegrationService.shorten(p.title()), null, p.originalPrice(), p.price(), null,
                    p.affiliateUrl(), Marketplace.SHOPEE, null, null, OfferStatus.ACTIVE);
            return new CloneProduct(offer, image(p.imageUrl()));
        });
    }

    private Optional<StoreProduct> find(UUID tenantId, String key) {
        if (!StoreIntegrationService.isKey(Marketplace.SHOPEE, key)) {
            return Optional.empty();
        }
        return stores.find(tenantId, Marketplace.SHOPEE, key, null).filter(p -> p.available() && p.price() != null);
    }

    private ProcessedImage image(String url) {
        return images.download(url).map(bytes -> {
            try {
                return processor.process(bytes);
            } catch (BusinessException ex) {
                log.warn("Foto do produto clonado recusada: {}", ex.getCode());
                return null;
            }
        }).orElse(null);
    }
}
