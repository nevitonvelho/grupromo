package com.grupix.store;

import com.grupix.offer.Marketplace;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreIntegrationRepository extends JpaRepository<StoreIntegration, UUID> {

    List<StoreIntegration> findByTenantId(UUID tenantId);

    Optional<StoreIntegration> findByTenantIdAndMarketplace(UUID tenantId, Marketplace marketplace);
}
