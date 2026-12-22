package com.grupix.extension;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExtensionSessionRepository extends JpaRepository<ExtensionSession, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ExtensionSession s where s.tokenHash = :hash")
    Optional<ExtensionSession> findByTokenHashForUpdate(@Param("hash") String hash);

    @Query("""
            select s from ExtensionSession s
            where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now
            order by s.createdAt desc
            """)
    List<ExtensionSession> findActiveByUser(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query("update ExtensionSession s set s.revokedAt = :now where s.userId = :userId and s.revokedAt is null")
    int revokeAllForUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
