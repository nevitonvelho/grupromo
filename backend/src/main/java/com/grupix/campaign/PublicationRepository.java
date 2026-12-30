package com.grupix.campaign;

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
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface PublicationRepository extends JpaRepository<Publication, UUID>, JpaSpecificationExecutor<Publication> {

    Optional<Publication> findByIdAndTenantId(UUID id, UUID tenantId);

    /** Ainda não enviadas, na ordem de envio. */
    @Query("""
            select p from Publication p
             where p.campaignId = :campaignId
               and p.status in (com.grupix.campaign.PublicationStatus.PENDING, com.grupix.campaign.PublicationStatus.PROCESSING)
             order by p.runNumber, p.seq""")
    List<Publication> findOpenInOrder(@Param("campaignId") UUID campaignId);

    /**
     * Publicações vencidas de campanhas ativas, ainda não enfileiradas (ou perdidas na fila). Em cada grupo, só a
     * primeira da rodada: a seguinte espera ela terminar, para a ordem planejada valer. Quem falhou e aguarda nova
     * tentativa não segura as demais.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select p from Publication p
             where p.status = com.grupix.campaign.PublicationStatus.PENDING
               and p.dueAt <= :now
               and (p.queuedAt is null or p.queuedAt < :lostBefore)
               and exists (select 1 from Campaign c where c.id = p.campaignId
                           and c.status = com.grupix.campaign.CampaignStatus.ACTIVE)
               and not exists (select 1 from Publication e where e.campaignId = p.campaignId
                           and e.runNumber = p.runNumber and e.groupId = p.groupId and e.seq < p.seq
                           and (e.status = com.grupix.campaign.PublicationStatus.PROCESSING
                                or e.status = com.grupix.campaign.PublicationStatus.PENDING and e.attempts = 0))
             order by p.dueAt, p.seq""")
    List<Publication> findReadyForUpdate(@Param("now") Instant now, @Param("lostBefore") Instant lostBefore, Limit limit);

    /**
     * Passa de PENDING para PROCESSING somente se ainda estiver pendente, vencida e com a campanha
     * ativa (compare-and-set): duas entregas da mesma mensagem nunca processam a mesma publicação.
     */
    @Modifying
    @Query(value = """
            update publications p set status = 'PROCESSING', processing_at = :now
             where p.id = :id and p.status = 'PENDING' and p.due_at <= :now
               and exists (select 1 from campaigns c where c.id = p.campaign_id and c.status = 'ACTIVE')""",
            nativeQuery = true)
    int claim(@Param("id") UUID id, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select p from Publication p
             where p.status = com.grupix.campaign.PublicationStatus.PROCESSING and p.processingAt < :before""")
    List<Publication> findStuckForUpdate(@Param("before") Instant before, Limit limit);

    @Query("""
            select count(p) > 0 from Publication p
             where p.campaignId = :campaignId and p.status in (com.grupix.campaign.PublicationStatus.PENDING,
                                                              com.grupix.campaign.PublicationStatus.PROCESSING)""")
    boolean hasOpenPublications(@Param("campaignId") UUID campaignId);

    /** Rodada só com canceladas, ao menos uma por produto que não existe mais ou esgotou na loja. */
    @Query("""
            select count(p) > 0 from Publication p
             where p.campaignId = :campaignId and p.runNumber = :run
               and exists (select 1 from Offer o where o.id = p.offerId and o.unavailableReason is not null)
               and not exists (select 1 from Publication e where e.campaignId = p.campaignId and e.runNumber = p.runNumber
                               and e.status <> com.grupix.campaign.PublicationStatus.CANCELLED)""")
    boolean wasRoundLostToUnavailableOffers(@Param("campaignId") UUID campaignId, @Param("run") int run);

    @Query("""
            select count(p) > 0 from Publication p
             where p.groupId = :groupId and p.offerId = :offerId
               and p.status = com.grupix.campaign.PublicationStatus.SENT and p.sentAt > :since""")
    boolean wasSentSince(@Param("groupId") UUID groupId, @Param("offerId") UUID offerId, @Param("since") Instant since);

    /** Produto clonado que já saiu ou está para sair no grupo. */
    @Query("""
            select count(p) > 0 from Publication p
             where p.groupId = :groupId and p.productKey = :key and p.createdAt > :since
               and p.status <> com.grupix.campaign.PublicationStatus.CANCELLED""")
    boolean hasProductSince(@Param("groupId") UUID groupId, @Param("key") String key, @Param("since") Instant since);

    /** Execuções (na clonagem, produtos) criadas desde {@code since}. */
    @Query("""
            select count(distinct p.runNumber) from Publication p
             where p.campaignId = :campaignId and p.createdAt > :since
               and p.status <> com.grupix.campaign.PublicationStatus.CANCELLED""")
    long countRunsSince(@Param("campaignId") UUID campaignId, @Param("since") Instant since);

    /** Cancela as pendentes dos grupos que saíram de uma clonagem. */
    @Modifying
    @Query("""
            update Publication p set p.status = com.grupix.campaign.PublicationStatus.CANCELLED, p.errorMessage = :reason
             where p.campaignId = :campaignId and p.status = com.grupix.campaign.PublicationStatus.PENDING
               and p.groupId not in :groupIds""")
    int cancelPendingOutsideGroups(@Param("campaignId") UUID campaignId, @Param("groupIds") Collection<UUID> groupIds,
                                   @Param("reason") String reason);

    /** O que já saiu nos grupos desde {@code since}, por qualquer campanha: [groupId, offerId]. */
    @Query("""
            select distinct p.groupId, p.offerId from Publication p
             where p.groupId in :groupIds and p.offerId is not null
               and p.status = com.grupix.campaign.PublicationStatus.SENT and p.sentAt > :since""")
    List<Object[]> findSentSince(@Param("groupIds") Collection<UUID> groupIds, @Param("since") Instant since);

    /** Última vez que cada oferta entrou numa rodada da campanha: [offerId, createdAt, runNumber]. */
    @Query("""
            select p.offerId, max(p.createdAt), max(p.runNumber) from Publication p
             where p.campaignId = :campaignId and p.offerId is not null
               and p.status <> com.grupix.campaign.PublicationStatus.CANCELLED
             group by p.offerId""")
    List<Object[]> findLastPlannedByOffer(@Param("campaignId") UUID campaignId);

    /** Último envio de cada oferta pela campanha: [offerId, sentAt]. */
    @Query("""
            select p.offerId, max(p.sentAt) from Publication p
             where p.campaignId = :campaignId and p.offerId is not null
               and p.status = com.grupix.campaign.PublicationStatus.SENT
             group by p.offerId""")
    List<Object[]> findLastSentByOffer(@Param("campaignId") UUID campaignId);

    @Modifying
    @Query("""
            update Publication p set p.status = com.grupix.campaign.PublicationStatus.CANCELLED, p.errorMessage = :reason
             where p.campaignId = :campaignId and p.status = com.grupix.campaign.PublicationStatus.PENDING""")
    int cancelPending(@Param("campaignId") UUID campaignId, @Param("reason") String reason);

    /** Cancela as pendentes de ofertas ou grupos que saíram da campanha numa edição. */
    @Modifying
    @Query("""
            update Publication p set p.status = com.grupix.campaign.PublicationStatus.CANCELLED, p.errorMessage = :reason
             where p.campaignId = :campaignId and p.status = com.grupix.campaign.PublicationStatus.PENDING
               and (p.offerId not in :offerIds or p.groupId not in :groupIds)""")
    int cancelPendingOutside(@Param("campaignId") UUID campaignId, @Param("offerIds") Collection<UUID> offerIds,
                             @Param("groupIds") Collection<UUID> groupIds, @Param("reason") String reason);

    /** Totais por campanha e status: [campaignId, status, count]. */
    @Query("""
            select p.campaignId, p.status, count(p) from Publication p
             where p.campaignId in :campaignIds group by p.campaignId, p.status""")
    List<Object[]> countByCampaignAndStatus(@Param("campaignIds") Collection<UUID> campaignIds);
}
