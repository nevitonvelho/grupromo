package com.grupix.offer.dto;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferService;
import com.grupix.offer.OfferStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OfferDtos {

    private OfferDtos() {
    }

    public record OfferRequest(
            @NotBlank(message = "Informe o título") @Size(max = 160, message = "Use no máximo 160 caracteres")
            String title,
            @Size(max = 2000, message = "Use no máximo 2000 caracteres") String description,
            @DecimalMin(value = "0.01", message = "Informe um valor maior que zero")
            @DecimalMax(value = "9999999999.99", message = "Valor muito alto")
            @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal originalPrice,
            @NotNull(message = "Informe o preço")
            @DecimalMin(value = "0.01", message = "Informe um valor maior que zero")
            @DecimalMax(value = "9999999999.99", message = "Valor muito alto")
            @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal promoPrice,
            @Size(max = 60, message = "Use no máximo 60 caracteres") String coupon,
            @NotBlank(message = "Informe o link do produto") @Size(max = 2048, message = "Link muito longo")
            String productUrl,
            Marketplace marketplace,
            @Size(max = 60, message = "Use no máximo 60 caracteres") String category,
            UUID imageId,
            OfferStatus status,
            /** Produto na loja (enviado pela extensão); omitido = mantém o vínculo atual. */
            @Size(max = 80) String sourceKey,
            @Size(max = 2048) String sourceUrl) {
    }

    /** Cupom da loja. {@code title} é o desconto ("R$ 20 OFF em eletrônicos"); sem código = ativado pelo link. */
    public record CouponRequest(
            @NotBlank(message = "Informe o desconto") @Size(max = 160, message = "Use no máximo 160 caracteres")
            String title,
            @Size(max = 60, message = "Use no máximo 60 caracteres") String coupon,
            @NotBlank(message = "Informe o link") @Size(max = 2048, message = "Link muito longo") String productUrl,
            Marketplace marketplace,
            @DecimalMin(value = "0.01", message = "Informe um valor maior que zero")
            @DecimalMax(value = "9999999999.99", message = "Valor muito alto")
            @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal minPurchase,
            Instant validUntil,
            @Size(max = 2000, message = "Use no máximo 2000 caracteres") String description,
            UUID imageId,
            OfferStatus status) {
    }

    /**
     * Resultado da conferência de preço na loja (extensão). {@code available=false}: produto esgotado,
     * a oferta é desativada. {@code reactivate}: reativa uma oferta inativa com o preço novo.
     */
    public record PriceCheckRequest(
            Boolean available,
            @DecimalMin(value = "0.01", message = "Informe um valor maior que zero")
            @DecimalMax(value = "9999999999.99", message = "Valor muito alto")
            @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal promoPrice,
            @DecimalMin(value = "0.01", message = "Informe um valor maior que zero")
            @DecimalMax(value = "9999999999.99", message = "Valor muito alto")
            @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal originalPrice,
            boolean reactivate,
            @Size(max = 80) String sourceKey,
            @Size(max = 2048) String sourceUrl) {

        public boolean isAvailable() {
            return available == null || available;
        }
    }

    public record PriceCheckResponse(OfferResponse offer, BigDecimal previousPromoPrice,
                                     BigDecimal previousOriginalPrice, boolean changed, boolean deactivated) {
    }

    public record OfferResponse(UUID id, String title, String description, BigDecimal originalPrice,
                                BigDecimal promoPrice, Integer discountPercent, String coupon, String productUrl,
                                Marketplace marketplace, String marketplaceLabel, String category, UUID imageId,
                                OfferStatus status, String sourceKey, String sourceUrl, Instant priceCheckedAt,
                                String unavailableReason, boolean couponDeal, BigDecimal minPurchase,
                                Instant validUntil, Instant createdAt, Instant updatedAt) {

        public static OfferResponse of(Offer o) {
            return new OfferResponse(o.getId(), o.getTitle(), o.getDescription(), o.getOriginalPrice(),
                    o.getPromoPrice(), o.discountPercent(), o.getCoupon(), o.getProductUrl(), o.getMarketplace(),
                    o.getMarketplace().label(), o.getCategory(), o.getImageId(), o.getStatus(), o.getSourceKey(),
                    o.getSourceUrl(), o.getPriceCheckedAt(), o.getUnavailableReason(), o.isCouponDeal(),
                    o.getMinPurchase(), o.getValidUntil(), o.getCreatedAt(),
                    o.getUpdatedAt());
        }
    }

    public record OfferPage(List<OfferResponse> items, long total, int page, int size) {
    }

    public record BulkDeleteRequest(
            @NotEmpty(message = "Selecione as ofertas")
            @Size(max = OfferService.MAX_BULK, message = "Exclua no máximo 2000 ofertas por vez") List<@NotNull UUID> ids) {
    }

    public record BulkDeleteResponse(int deleted) {
    }

    public record MarketplaceOption(Marketplace value, String label) {
    }
}
