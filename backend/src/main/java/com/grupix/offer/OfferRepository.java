package com.grupix.offer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OfferRepository extends JpaRepository<Offer, UUID>, JpaSpecificationExecutor<Offer> {

    Optional<Offer> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Offer> findAllByTenantIdAndIdIn(UUID tenantId, java.util.Collection<UUID> ids);

    long countByTenantId(UUID tenantId);

    List<Offer> findTop5ByTenantIdAndSourceKeyOrderByCreatedAtDesc(UUID tenantId, String sourceKey);

    @Query("""
            select o from Offer o
             where o.tenantId = :tenantId and o.status = com.grupix.offer.OfferStatus.ACTIVE
               and o.sourceUrl is not null
               and (o.priceCheckedAt is null or o.priceCheckedAt < :before)
             order by o.priceCheckedAt asc nulls first, o.createdAt asc""")
    List<Offer> findDueForPriceCheck(@Param("tenantId") UUID tenantId, @Param("before") java.time.Instant before,
                                     org.springframework.data.domain.Limit limit);

    /** Uma página de produto da loja, para testar a conexão: de preferência a conferida há menos tempo. */
    @Query("""
            select o from Offer o
             where o.tenantId = :tenantId and o.sourceUrl is not null and o.sourceKey like concat(:store, ':%')
             order by case when o.status = com.grupix.offer.OfferStatus.ACTIVE then 0 else 1 end,
                      o.priceCheckedAt desc nulls last""")
    List<Offer> findSamples(@Param("tenantId") UUID tenantId, @Param("store") String store,
                            org.springframework.data.domain.Limit limit);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Offer o set o.status = com.grupix.offer.OfferStatus.INACTIVE, o.unavailableReason = :reason, o.updatedAt = :now
             where o.couponDeal = true and o.status = com.grupix.offer.OfferStatus.ACTIVE and o.validUntil <= :now""")
    int expireCoupons(@Param("now") java.time.Instant now, @Param("reason") String reason);

    @Query("""
            select distinct o.category from Offer o
             where o.tenantId = :tenantId and o.category is not null
             order by o.category""")
    List<String> findCategories(@Param("tenantId") UUID tenantId);
}
