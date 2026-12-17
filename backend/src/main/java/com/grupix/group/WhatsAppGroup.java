package com.grupix.group;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/** Grupo do WhatsApp sincronizado para uma empresa. Os números que publicam nele ficam em {@link GroupSender}. */
@Entity
@Table(name = "whatsapp_groups")
public class WhatsAppGroup implements Persistable<UUID> {

    static final int MAX_NAME = 200;

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 80, updatable = false)
    private String jid;

    @Column(nullable = false, length = MAX_NAME)
    private String name;

    @Column(name = "participants_count")
    private Integer participantsCount;

    @Column(nullable = false)
    private boolean announce;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private boolean favorite;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** ID gerado pela aplicação: informa ao Spring Data que é inserção (evita um SELECT por registro). */
    @Transient
    private boolean isNew = true;

    protected WhatsAppGroup() {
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

    public WhatsAppGroup(UUID tenantId, String jid) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.jid = jid;
        this.name = jid;
    }

    /** Aplica dados vindos do WhatsApp; campos {@code null} (desconhecidos) são mantidos. */
    public void applyMetadata(String subject, Integer size, Boolean announce, Instant syncedAt) {
        if (subject != null && !subject.isBlank()) {
            String trimmed = subject.strip();
            this.name = trimmed.length() > MAX_NAME ? trimmed.substring(0, MAX_NAME) : trimmed;
        }
        if (size != null) {
            this.participantsCount = size;
        }
        if (announce != null) {
            this.announce = announce;
        }
        if (syncedAt != null) {
            this.lastSyncedAt = syncedAt;
        }
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getJid() {
        return jid;
    }

    public String getName() {
        return name;
    }

    public Integer getParticipantsCount() {
        return participantsCount;
    }

    public boolean isAnnounce() {
        return announce;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isFavorite() {
        return favorite;
    }

    public void setFavorite(boolean favorite) {
        this.favorite = favorite;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }
}
