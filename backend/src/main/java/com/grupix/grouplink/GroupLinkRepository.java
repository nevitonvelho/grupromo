package com.grupix.grouplink;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface GroupLinkRepository extends JpaRepository<GroupLink, UUID> {

    Optional<GroupLink> findByIdAndTenantId(UUID id, UUID tenantId);

    List<GroupLink> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<GroupLink> findAllByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    Optional<GroupLink> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByTenantIdAndNameIgnoreCase(UUID tenantId, String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from GroupLink l where l.id = :id")
    Optional<GroupLink> findByIdForUpdate(@Param("id") UUID id);

    /** Links ativos a conferir; SKIP LOCKED permite vários workers. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select l from GroupLink l
             where l.enabled = true and (l.checkedAt is null or l.checkedAt < :before)
             order by l.checkedAt nulls first""")
    List<GroupLink> findDueForUpdate(@Param("before") Instant before, Limit limit);

    @Modifying
    @Query("update GroupLink l set l.clicks = l.clicks + 1 where l.id = :id")
    void countClick(@Param("id") UUID id);
}
