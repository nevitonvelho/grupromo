package com.grupix.campaign;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface CampaignRepository extends JpaRepository<Campaign, UUID>, JpaSpecificationExecutor<Campaign> {

    Optional<Campaign> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id and c.tenantId = :tenantId")
    Optional<Campaign> findForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id")
    Optional<Campaign> findByIdForUpdate(@Param("id") UUID id);

    /** Campanhas com execução vencida; SKIP LOCKED permite vários workers sem disputa. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select c from Campaign c
             where c.status = com.grupix.campaign.CampaignStatus.ACTIVE and c.nextRunAt <= :now
             order by c.nextRunAt""")
    List<Campaign> findDueForUpdate(@Param("now") Instant now, Limit limit);

    /** Campanhas ativas ou pausadas que usam o número. */
    @Query("""
            select c from Campaign c join c.instanceIds i
             where i = :instanceId and c.status in (com.grupix.campaign.CampaignStatus.ACTIVE,
                                                    com.grupix.campaign.CampaignStatus.PAUSED)""")
    List<Campaign> findOpenByInstance(@Param("instanceId") UUID instanceId);

    long countByTenantIdAndStatus(UUID tenantId, CampaignStatus status);
}
