package com.grupix.group;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Consultas sempre filtradas por tenant (as buscas paginadas usam {@link GroupSpecifications}). */
public interface WhatsAppGroupRepository extends JpaRepository<WhatsAppGroup, UUID>,
        JpaSpecificationExecutor<WhatsAppGroup> {

    Optional<WhatsAppGroup> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<WhatsAppGroup> findByTenantIdAndJid(UUID tenantId, String jid);

    List<WhatsAppGroup> findAllByTenantIdAndJidIn(UUID tenantId, Collection<String> jids);

    List<WhatsAppGroup> findAllByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    long countByTenantId(UUID tenantId);

    long countByTenantIdAndActiveTrue(UUID tenantId);
}
