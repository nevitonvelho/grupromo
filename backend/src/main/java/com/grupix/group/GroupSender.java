package com.grupix.group;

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

/**
 * Relação entre um grupo e um número da empresa que participa dele.
 *
 * <p>Um grupo pode ter vários números; {@code priority} define o principal (1) e os alternativos.
 * O número só pode publicar se participar do grupo e, em grupos fechados a administradores,
 * for administrador.
 */
@Entity
@Table(name = "group_senders")
public class GroupSender implements Persistable<UUID> {

    /** Depois disso as publicações não esperam mais a promoção; o worker segue tentando, até uma vez por dia. */
    public static final int MAX_PROMOTE_ATTEMPTS = 5;

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "group_id", nullable = false, updatable = false)
    private UUID groupId;

    @Column(name = "instance_id", nullable = false, updatable = false)
    private UUID instanceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SenderRole role = SenderRole.MEMBER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SenderStatus status = SenderStatus.ACTIVE;

    @Column(nullable = false)
    private int priority;

    @Column(name = "promote_attempts", nullable = false)
    private int promoteAttempts;

    @Column(name = "promote_next_at")
    private Instant promoteNextAt;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** ID gerado pela aplicação: informa ao Spring Data que é inserção (evita um SELECT por registro). */
    @Transient
    private boolean isNew = true;

    protected GroupSender() {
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

    public GroupSender(UUID tenantId, UUID groupId, UUID instanceId, int priority) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.groupId = groupId;
        this.instanceId = instanceId;
        this.priority = priority;
    }

    /** O número foi visto no grupo. {@code role} nulo = papel desconhecido nesta atualização (mantém o atual). */
    public void seen(SenderRole role, Instant at) {
        if (role != null) {
            this.role = role;
        }
        this.status = SenderStatus.ACTIVE;
        this.lastSeenAt = at;
    }

    public void markRemoved() {
        this.status = SenderStatus.REMOVED;
    }

    /** Pode publicar no grupo agora (sem considerar se o número está conectado). */
    public boolean canSend(WhatsAppGroup group) {
        return status == SenderStatus.ACTIVE && (!group.isAnnounce() || role.isAdmin());
    }

    /** Participante comum que ainda pode ser promovido por outro número da empresa. */
    public boolean awaitsPromotion() {
        return status == SenderStatus.ACTIVE && !role.isAdmin() && promoteAttempts < MAX_PROMOTE_ATTEMPTS;
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public UUID getGroupId() {
        return groupId;
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public SenderRole getRole() {
        return role;
    }

    public SenderStatus getStatus() {
        return status;
    }

    public int getPriority() {
        return priority;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }
}
