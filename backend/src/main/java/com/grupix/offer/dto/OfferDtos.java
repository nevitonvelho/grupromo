package com.grupix.offer.dto;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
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
            OfferStatus status) {
    }

    public record OfferResponse(UUID id, String title, String description, BigDecimal originalPrice,
                                BigDecimal promoPrice, Integer discountPercent, String coupon, String productUrl,
                                Marketplace marketplace, String marketplaceLabel, String category, UUID imageId,
                                OfferStatus status, Instant createdAt, Instant updatedAt) {

        public static OfferResponse of(Offer o) {
            return new OfferResponse(o.getId(), o.getTitle(), o.getDescription(), o.getOriginalPrice(),
                    o.getPromoPrice(), o.discountPercent(), o.getCoupon(), o.getProductUrl(), o.getMarketplace(),
                    o.getMarketplace().label(), o.getCategory(), o.getImageId(), o.getStatus(), o.getCreatedAt(),
                    o.getUpdatedAt());
        }
    }

    public record OfferPage(List<OfferResponse> items, long total, int page, int size) {
    }

    public record MarketplaceOption(Marketplace value, String label) {
    }
}
