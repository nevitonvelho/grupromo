package com.grupix.whatsapp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Número de WhatsApp de um cliente, mapeado 1:1 para uma instância da Evolution API. */
@Entity
@Table(name = "whatsapp_instances")
public class WhatsAppInstance {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "display_name", nullable = false, length = 60)
    private String displayName;

    @Column(name = "evolution_name", nullable = false, length = 80, updatable = false)
    private String evolutionName;

    @Column(name = "webhook_secret_hash", nullable = false, length = 64)
    private String webhookSecretHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InstanceStatus status = InstanceStatus.PENDING;

    /** A Evolution envia as mensagens deste número (acompanha grupos de uma clonagem). */
    @Column(name = "listens_messages", nullable = false)
    private boolean listensMessages;

    @Column(name = "status_reason", length = 160)
    private String statusReason;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(name = "profile_name", length = 120)
    private String profileName;

    @Column(name = "connected_at")
    private Instant connectedAt;

    @Column(name = "last_status_at")
    private Instant lastStatusAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "groups_sync_status", nullable = false, length = 20)
    private GroupSyncStatus groupsSyncStatus = GroupSyncStatus.NEVER;

    @Column(name = "groups_sync_started_at")
    private Instant groupsSyncStartedAt;

    @Column(name = "groups_synced_at")
    private Instant groupsSyncedAt;

    @Column(name = "groups_sync_error", length = 160)
    private String groupsSyncError;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WhatsAppInstance() {
    }

    public WhatsAppInstance(UUID tenantId, String displayName, String webhookSecretHash) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.displayName = displayName;
        this.evolutionName = "gx-" + id.toString().replace("-", "");
        this.webhookSecretHash = webhookSecretHash;
        this.lastStatusAt = Instant.now();
    }

    /** Aplica uma mudança de estado. Retorna true se o status mudou. */
    public boolean changeStatus(InstanceStatus newStatus, String reason, Instant at) {
        boolean changed = this.status != newStatus;
        if (newStatus == InstanceStatus.CONNECTED && changed) {
            this.connectedAt = at;
        }
        this.status = newStatus;
        this.statusReason = reason;
        this.lastStatusAt = at;
        return changed;
    }

    public void updateProfile(String phoneNumber, String profileName) {
        if (phoneNumber != null) {
            this.phoneNumber = phoneNumber;
        }
        if (profileName != null) {
            this.profileName = profileName;
        }
    }

    public void markGroupsSynced(Instant at) {
        this.groupsSyncStatus = GroupSyncStatus.DONE;
        this.groupsSyncedAt = at;
        this.groupsSyncError = null;
    }

    public void markGroupsSyncFailed(String error) {
        this.groupsSyncStatus = GroupSyncStatus.FAILED;
        this.groupsSyncError = error;
    }

    public GroupSyncStatus getGroupsSyncStatus() {
        return groupsSyncStatus;
    }

    public Instant getGroupsSyncStartedAt() {
        return groupsSyncStartedAt;
    }

    public Instant getGroupsSyncedAt() {
        return groupsSyncedAt;
    }

    public String getGroupsSyncError() {
        return groupsSyncError;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getEvolutionName() {
        return evolutionName;
    }

    public String getWebhookSecretHash() {
        return webhookSecretHash;
    }

    /** Webhook refeito: segredo novo e, com ele, os eventos escolhidos. */
    void webhookConfigured(String secretHash, boolean listensMessages) {
        this.webhookSecretHash = secretHash;
        this.listensMessages = listensMessages;
    }

    void setWebhookSecretHash(String webhookSecretHash) {
        this.webhookSecretHash = webhookSecretHash;
    }

    public InstanceStatus getStatus() {
        return status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getProfileName() {
        return profileName;
    }

    public Instant getConnectedAt() {
        return connectedAt;
    }

    public Instant getLastStatusAt() {
        return lastStatusAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
