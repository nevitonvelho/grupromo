package com.grupix.whatsapp;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Consultas de negócio sempre filtradas por tenant. {@link #findById} é usado apenas pelos webhooks. */
public interface WhatsAppInstanceRepository extends JpaRepository<WhatsAppInstance, UUID> {

    List<WhatsAppInstance> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<WhatsAppInstance> findByIdAndTenantId(UUID id, UUID tenantId);

    /**
     * Versão com bloqueio da linha: serializa ações do usuário e webhooks sobre o mesmo número
     * (ex.: webhook de desconexão chegando enquanto o número é excluído).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from WhatsAppInstance i where i.id = :id and i.tenantId = :tenantId")
    Optional<WhatsAppInstance> findForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from WhatsAppInstance i where i.id = :id")
    Optional<WhatsAppInstance> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByTenantIdAndDisplayNameIgnoreCase(UUID tenantId, String displayName);

    long countByTenantId(UUID tenantId);

    List<WhatsAppInstance> findAllByTenantIdAndStatus(UUID tenantId, InstanceStatus status);

    /**
     * Marca o início de uma sincronização de grupos, se não houver outra em andamento.
     * Uma sincronização iniciada antes de {@code staleBefore} é considerada abandonada
     * (ex.: o servidor reiniciou no meio dela).
     *
     * @return 1 se esta chamada obteve a sincronização; 0 se outra já está rodando
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update WhatsAppInstance i
               set i.groupsSyncStatus = com.grupix.whatsapp.GroupSyncStatus.RUNNING,
                   i.groupsSyncStartedAt = :now, i.groupsSyncError = null
             where i.id = :id
               and (i.groupsSyncStatus <> com.grupix.whatsapp.GroupSyncStatus.RUNNING
                    or i.groupsSyncStartedAt < :staleBefore)""")
    int claimGroupSync(@Param("id") UUID id, @Param("now") Instant now, @Param("staleBefore") Instant staleBefore);
}
