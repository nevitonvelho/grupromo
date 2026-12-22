package com.grupix.group;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.Collection;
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

/** Consultas sempre filtradas por tenant (as buscas paginadas usam {@link GroupSpecifications}). */
public interface WhatsAppGroupRepository extends JpaRepository<WhatsAppGroup, UUID>,
        JpaSpecificationExecutor<WhatsAppGroup> {

    Optional<WhatsAppGroup> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<WhatsAppGroup> findByTenantIdAndJid(UUID tenantId, String jid);

    List<WhatsAppGroup> findAllByTenantIdAndJidIn(UUID tenantId, Collection<String> jids);

    List<WhatsAppGroup> findAllByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    long countByTenantId(UUID tenantId);

    List<WhatsAppGroup> findAllByLinkIdOrderByLinkSeqAsc(UUID linkId);

    /** Grupos das sequências que já foram destino do link (os preparados, ainda vazios, ficam de fora). */
    @Query("""
            select g from WhatsAppGroup g
             where g.linkId in :linkIds and g.active = true
               and g.linkState in (com.grupix.group.WhatsAppGroup.LinkState.CURRENT,
                                   com.grupix.group.WhatsAppGroup.LinkState.FULL)""")
    List<WhatsAppGroup> findPublishableInLinks(
            @Param("linkIds") Collection<UUID> linkIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from WhatsAppGroup g where g.id = :id")
    Optional<WhatsAppGroup> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from WhatsAppGroup g where g.linkId = :linkId order by g.linkSeq")
    List<WhatsAppGroup> findAllByLinkIdForUpdate(@Param("linkId") UUID linkId);

    /** Grupos com configurações a aplicar no WhatsApp; SKIP LOCKED permite vários workers. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select g from WhatsAppGroup g
             where g.pendingSettings <> '' and g.linkId is not null and g.settingsNextAt <= :now
             order by g.settingsNextAt, g.linkSeq""")
    List<WhatsAppGroup> findPendingSettingsForUpdate(@Param("now") Instant now, Limit limit);

    long countByTenantIdAndActiveTrue(UUID tenantId);
}
