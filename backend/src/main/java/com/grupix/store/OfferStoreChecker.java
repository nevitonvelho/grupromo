package com.grupix.store;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferService;
import com.grupix.offer.OfferStatus;
import com.grupix.offer.dto.OfferDtos.OfferResponse;
import com.grupix.offer.dto.OfferDtos.PriceCheckRequest;
import com.grupix.shared.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Confere uma oferta na API da loja: atualiza o preço ou, se o produto não existe mais ou esgotou, desativa a
 * oferta com o motivo. Só vale para lojas com API conectada pela empresa; as demais ofertas ficam como estão.
 */
@Service
public class OfferStoreChecker {

    private static final Logger log = LoggerFactory.getLogger(OfferStoreChecker.class);
    /** A mesma oferta vai a vários grupos em seguida: uma consulta serve para todos. */
    static final Duration FRESH = Duration.ofMinutes(10);
    /** No Mercado Livre cada consulta abre a página do produto: menos visitas. */
    static final Duration FRESH_PAGE = Duration.ofHours(1);
    /** Sem resposta da loja, o último preço ainda vale por este tempo (o mesmo do aviso de preço desatualizado). */
    static final Duration FALLBACK = Duration.ofHours(24);

    private final StoreIntegrationService stores;
    private final OfferService offers;

    public OfferStoreChecker(StoreIntegrationService stores, OfferService offers) {
        this.stores = stores;
        this.offers = offers;
    }

    /** {@code link}: link curto do Mercado Livre, lido sem conta conectada (a chave pode faltar). */
    private record Target(Marketplace store, String key, String link) {
    }

    /**
     * Antes de publicar. A oferta fica atualizada no banco (ou desativada).
     *
     * @return motivo para não enviar agora, quando a loja não responde e o preço salvo já é antigo; senão, vazio
     */
    public Optional<String> beforeSending(Offer offer) {
        Instant now = Instant.now();
        Instant checked = offer.getPriceCheckedAt();
        Target target = target(offer).orElse(null);
        if (offer.getStatus() != OfferStatus.ACTIVE || target == null) {
            return Optional.empty();
        }
        Duration fresh = target.store() == Marketplace.MERCADO_LIVRE ? FRESH_PAGE : FRESH;
        if ((checked != null && checked.isAfter(now.minus(fresh))) 
                || (target.link() == null && !stores.isConnected(offer.getTenantId(), target.store()))) {
            return Optional.empty();
        }
        try {
            check(offer, target, null);
            return Optional.empty();
        } catch (BusinessException ex) {
            log.warn("Oferta {}: preço não conferido na loja ({})", offer.getId(), ex.getCode());
            return checked != null && checked.isAfter(now.minus(FALLBACK)) ? Optional.empty()
                    : Optional.of("Não foi possível conferir o preço na loja. " + ex.getMessage());
        }
    }

    /** Conferência pedida na tela. Uma oferta que saiu sozinha volta a ficar ativa se o produto voltou. */
    public OfferResponse checkNow(UUID tenantId, UUID userId, UUID offerId) {
        Offer offer = offers.require(tenantId, offerId);
        Target target = target(offer).orElseThrow(() -> new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                "store-check-unsupported", "Só conferimos por aqui ofertas ligadas a um produto da Amazon ou da Shopee, ou com link meli.la do Mercado Livre."));
        stores.limitChecks(tenantId);
        return check(offer, target, userId);
    }

    private OfferResponse check(Offer offer, Target target, UUID userId) {
        boolean meli = target.store() == Marketplace.MERCADO_LIVRE;
        String store = target.store().label();
        String in = (meli ? "no " : "na ") + store;
        StoreProduct product = target.link() != null ? stores.findByLink(offer.getTenantId(), target.link(), target.key())
                : stores.find(offer.getTenantId(), target.store(), target.key()).orElse(null);
        if (product == null || !product.available()) {
            String reason = product != null ? "O produto está esgotado ou pausado " + in + "."
                    : target.store() == Marketplace.SHOPEE
                    ? "O produto não existe mais na Shopee ou saiu do programa de afiliados."
                    : "O produto não existe mais " + in + ".";
            return offers.checkPrice(offer.getTenantId(), userId, offer.getId(),
                    new PriceCheckRequest(false, null, null, false, null, null), reason).offer();
        }
        if (product.price() == null) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "store-unavailable",
                    (meli ? "O " : "A ") + store + " não informou o preço deste produto.");
        }
        BigDecimal price = product.price();
        BigDecimal original = product.originalPrice();
        if (target.link() != null) {
            price = keepCents(price, offer.getPromoPrice());
            original = keepCents(original, offer.getOriginalPrice());
        }
        if (target.store() == Marketplace.SHOPEE && price.compareTo(offer.getPromoPrice()) == 0) {
            original = offer.getOriginalPrice(); // a Shopee não informa o preço "de": sem mudança, o salvo continua valendo
        }
        return offers.checkPrice(offer.getTenantId(), userId, offer.getId(),
                new PriceCheckRequest(true, price, original, offer.getUnavailableReason() != null, null, null),
                null).offer();
    }

    /** A página do link omite os centavos dos valores altos ("R$ 1.303" para 1.303,33): sem mudança, vale o salvo. */
    private static BigDecimal keepCents(BigDecimal shown, BigDecimal saved) {
        return shown != null && saved != null && shown.compareTo(saved.setScale(0, RoundingMode.DOWN)) == 0 ? saved : shown;
    }

    private static Optional<Target> target(Offer offer) {
        if (offer.isCouponDeal()) {
            return Optional.empty(); // o link leva a uma página de cupons, não a um produto
        }
        if (MercadoLivreClient.isShareLink(offer.getProductUrl())) {
            String key = offer.getSourceKey();
            return Optional.of(new Target(Marketplace.MERCADO_LIVRE,
                    key != null && StoreIntegrationService.isKey(Marketplace.MERCADO_LIVRE, key) ? key : null,
                    offer.getProductUrl()));
        }
        for (Marketplace store : StoreIntegrationService.STORES) {
            String key = offer.getSourceKey();
            if (key == null) {
                key = ProductLinks.key(store, offer.getProductUrl()).orElse(null);
            }
            if (key != null && store != Marketplace.MERCADO_LIVRE && StoreIntegrationService.isKey(store, key)) {
                return Optional.of(new Target(store, key, null));
            }
        }
        return Optional.empty();
    }
}
