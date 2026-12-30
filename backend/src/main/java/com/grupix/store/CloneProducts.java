package com.grupix.store;

import com.grupix.media.ImageProcessor;
import com.grupix.media.ImageProcessor.ProcessedImage;
import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferStatus;
import com.grupix.shared.error.BusinessException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** Produtos clonados: tudo vem da loja a cada uso, com o link da empresa; nada vai para o cadastro (nem a foto). */
@Service
public class CloneProducts {

    private static final Logger log = LoggerFactory.getLogger(CloneProducts.class);
    private static final Duration LINK_TTL = Duration.ofHours(6);

    private final StoreIntegrationService stores;
    private final ShopeeAffiliateClient shopee;
    private final StoreImageDownloader images;
    private final ImageProcessor processor;
    private final StringRedisTemplate redis;

    public CloneProducts(StoreIntegrationService stores, ShopeeAffiliateClient shopee, StoreImageDownloader images,
                         ImageProcessor processor, StringRedisTemplate redis) {
        this.redis = redis;
        this.stores = stores;
        this.shopee = shopee;
        this.images = images;
        this.processor = processor;
    }

    /** {@code offer} só existe em memória; {@code image} é nula se a loja não entregou a foto. */
    public record CloneProduct(Offer offer, ProcessedImage image) {
    }

    /** Produto por trás do link de outra pessoa. {@code title} pode faltar; {@code url} só no Mercado Livre. */
    public record Source(String key, String url, String title) {
    }

    /** Vazio se o link não leva a um produto à venda ou se a empresa não conectou a loja. */
    public Optional<Source> source(UUID tenantId, String link) {
        boolean shopeeLink = ShopeeAffiliateClient.isLink(link);
        if (!stores.isConnected(tenantId, shopeeLink ? Marketplace.SHOPEE : Marketplace.MERCADO_LIVRE)) {
            return Optional.empty();
        }
        if (shopeeLink) {
            try {
                return shopee.resolve(link).map(key -> new Source(key, null, null));
            } catch (StoreException ex) {
                throw StoreIntegrationService.translate(ex);
            }
        }
        if (MercadoLivreClient.isShareLink(link)) {
            StoreProduct p = stores.findByLink(tenantId, link, null);
            return p.available() && p.price() != null && p.key() != null && p.pageUrl() != null
                    ? Optional.of(new Source(p.key(), p.pageUrl(), StoreIntegrationService.shorten(p.title()))) : Optional.empty();
        }
        return MercadoLivreClient.productPage(link)
                .flatMap(page -> MercadoLivreClient.keyOf(page).map(key -> new Source(key, page, null)));
    }

    /** Título, se o produto está à venda e participa do programa de afiliados. */
    public Optional<String> title(UUID tenantId, Source source) {
        return source.title() != null ? Optional.of(source.title())
                : find(tenantId, source.key(), source.url()).map(p -> StoreIntegrationService.shorten(p.title()));
    }

    /** Dados do momento para o envio; vazio = não está mais à venda. */
    public Optional<CloneProduct> load(UUID tenantId, String key, String url) {
        return find(tenantId, key, url).map(p -> {
            Offer offer = new Offer(tenantId, null);
            offer.update(StoreIntegrationService.shorten(p.title()), null, p.originalPrice(), p.price(), null, p.affiliateUrl(),
                    url == null ? Marketplace.SHOPEE : Marketplace.MERCADO_LIVRE, null, null, OfferStatus.ACTIVE);
            return new CloneProduct(offer, image(p.imageUrl()));
        });
    }

    private Optional<StoreProduct> find(UUID tenantId, String key, String url) {
        Optional<StoreProduct> product = url == null
                ? stores.find(tenantId, Marketplace.SHOPEE, key) : Optional.of(findMeli(tenantId, key, url));
        return product.filter(p -> p.available() && p.price() != null);
    }

    /** O link da empresa é a única coisa guardada, por algumas horas: serve a todos os grupos com um só pedido ao site. */
    private StoreProduct findMeli(UUID tenantId, String key, String url) {
        String cacheKey = "clone:link:" + tenantId + ":" + key;
        String link = redis.opsForValue().get(cacheKey);
        if (link == null) {
            link = stores.createMeliLink(tenantId, url);
            redis.opsForValue().set(cacheKey, link, LINK_TTL);
        }
        StoreProduct p = stores.findByLink(tenantId, link, key);
        return new StoreProduct(p.key(), p.title(), p.price(), p.originalPrice(), null, null, p.available(),
                largeJpeg(p.imageUrl()), p.pageUrl(), link, null, null);
    }

    /** "…-O.webp" → "…-F.jpg": a mesma foto, em tamanho grande e num formato que o WhatsApp aceita. */
    static String largeJpeg(String url) {
        return url == null ? null : url.replaceFirst("-[A-Z]\\.(?:webp|jpg)$", "-F.jpg");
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
