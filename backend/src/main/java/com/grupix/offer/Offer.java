package com.grupix.offer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "offers")
public class Offer implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(length = 2000)
    private String description;

    @Column(name = "original_price", precision = 12, scale = 2)
    private BigDecimal originalPrice;

    @Column(name = "promo_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal promoPrice;

    @Column(length = 60)
    private String coupon;

    @Column(name = "product_url", nullable = false, length = 2048)
    private String productUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Marketplace marketplace;

    @Column(length = 60)
    private String category;

    @Column(name = "image_id")
    private UUID imageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfferStatus status = OfferStatus.ACTIVE;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew = true;

    protected Offer() {
    }

    public Offer(UUID tenantId, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.createdBy = createdBy;
    }

    /** Cópia com os mesmos dados (inclusive a imagem), como nova oferta. */
    public Offer duplicate(UUID userId, String newTitle) {
        Offer copy = new Offer(tenantId, userId);
        copy.update(newTitle, description, originalPrice, promoPrice, coupon, productUrl, marketplace, category,
                imageId, status);
        return copy;
    }

    public void update(String title, String description, BigDecimal originalPrice, BigDecimal promoPrice,
                       String coupon, String productUrl, Marketplace marketplace, String category, UUID imageId,
                       OfferStatus status) {
        this.title = title;
        this.description = description;
        this.originalPrice = originalPrice;
        this.promoPrice = promoPrice;
        this.coupon = coupon;
        this.productUrl = productUrl;
        this.marketplace = marketplace;
        this.category = category;
        this.imageId = imageId;
        this.status = status;
    }

    /** Percentual de desconto arredondado para baixo; {@code null} sem preço original. */
    public Integer discountPercent() {
        if (originalPrice == null || originalPrice.signum() <= 0 || promoPrice.compareTo(originalPrice) >= 0) {
            return null;
        }
        return originalPrice.subtract(promoPrice).multiply(BigDecimal.valueOf(100))
                .divide(originalPrice, 0, RoundingMode.DOWN).intValue();
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getOriginalPrice() {
        return originalPrice;
    }

    public BigDecimal getPromoPrice() {
        return promoPrice;
    }

    public String getCoupon() {
        return coupon;
    }

    public String getProductUrl() {
        return productUrl;
    }

    public Marketplace getMarketplace() {
        return marketplace;
    }

    public String getCategory() {
        return category;
    }

    public UUID getImageId() {
        return imageId;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
