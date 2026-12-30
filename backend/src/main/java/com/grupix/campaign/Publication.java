package com.grupix.campaign;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

/** Uma oferta enviada (ou a enviar) a um grupo, em uma execução da campanha. */
@Entity
@Table(name = "publications")
public class Publication implements Persistable<UUID> {

    static final int MAX_ERROR = 300;

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "run_number", nullable = false, updatable = false)
    private int runNumber;

    @Column(nullable = false, updatable = false)
    private int seq;

    @Column(name = "offer_id")
    private UUID offerId;

    /** Produto clonado, buscado na loja na hora do envio (sem oferta no cadastro). */
    @Column(name = "product_key", length = 80, updatable = false)
    private String productKey;

    @Column(name = "product_url", length = 2048, updatable = false)
    private String productUrl;

    @Column(name = "group_id")
    private UUID groupId;

    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(name = "offer_title", nullable = false, length = 160)
    private String offerTitle;

    @Column(name = "group_name", nullable = false, length = 200)
    private String groupName;

    @Column(name = "instance_name", length = 60)
    private String instanceName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PublicationStatus status = PublicationStatus.PENDING;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Column(name = "queued_at")
    private Instant queuedAt;

    @Column(name = "processing_at")
    private Instant processingAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "error_message", length = MAX_ERROR)
    private String errorMessage;

    @Column(name = "wa_message_id", length = 100)
    private String waMessageId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew = true;

    protected Publication() {
    }

    public Publication(Campaign campaign, int runNumber, int seq, UUID offerId, String offerTitle, UUID groupId,
                       String groupName, Instant dueAt) {
        this.id = UUID.randomUUID();
        this.tenantId = campaign.getTenantId();
        this.campaignId = campaign.getId();
        this.runNumber = runNumber;
        this.seq = seq;
        this.offerId = offerId;
        this.offerTitle = offerTitle;
        this.groupId = groupId;
        this.groupName = groupName;
        this.dueAt = dueAt;
    }

    public static Publication ofProduct(Campaign campaign, int runNumber, int seq, String productKey, String productUrl,
                                        String title, UUID groupId, String groupName, Instant dueAt) {
        Publication p = new Publication(campaign, runNumber, seq, null, title, groupId, groupName, dueAt);
        p.productKey = productKey;
        p.productUrl = productUrl;
        return p;
    }

    public void markQueued(Instant at) {
        this.queuedAt = at;
    }

    /** Volta para a fila para ser tentada em {@code at} (sem contar como tentativa). */
    public void postpone(Instant at) {
        this.status = PublicationStatus.PENDING;
        this.dueAt = at;
        this.queuedAt = null;
        this.processingAt = null;
    }

    /** Falha temporária: conta a tentativa e agenda a próxima. */
    public void retryAt(Instant at, String error) {
        this.attempts++;
        this.errorMessage = truncate(error);
        postpone(at);
    }

    public void markSent(UUID instanceId, String instanceName, String waMessageId, Instant at) {
        this.attempts++;
        this.status = PublicationStatus.SENT;
        this.instanceId = instanceId;
        this.instanceName = instanceName;
        this.waMessageId = waMessageId == null || waMessageId.length() <= 100 ? waMessageId : waMessageId.substring(0, 100);
        this.sentAt = at;
        this.errorMessage = null;
        this.processingAt = null;
    }

    public void markFailed(String error, boolean countAttempt) {
        if (countAttempt) {
            this.attempts++;
        }
        this.status = PublicationStatus.FAILED;
        this.errorMessage = truncate(error);
        this.processingAt = null;
    }

    public void cancel(String reason) {
        this.status = PublicationStatus.CANCELLED;
        this.errorMessage = truncate(reason);
        this.processingAt = null;
    }

    /** Número usado na tentativa (registrado também em falhas, para o histórico). */
    public void usedInstance(UUID instanceId, String instanceName) {
        this.instanceId = instanceId;
        this.instanceName = instanceName;
    }

    private static String truncate(String s) {
        return s == null || s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public int getRunNumber() {
        return runNumber;
    }

    public int getSeq() {
        return seq;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public String getProductUrl() {
        return productUrl;
    }

    public String getProductKey() {
        return productKey;
    }

    public UUID getGroupId() {
        return groupId;
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public String getOfferTitle() {
        return offerTitle;
    }

    public String getGroupName() {
        return groupName;
    }

    public String getInstanceName() {
        return instanceName;
    }

    public PublicationStatus getStatus() {
        return status;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
