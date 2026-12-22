package com.grupix.grouplink;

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
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

/**
 * Link de convite com rotação: {@code /g/{slug}} leva ao grupo atual da sequência. Ao atingir
 * {@code prepareAt} participantes, o próximo grupo ("Nome #02") é criado; em {@code switchAt}, o
 * link passa a apontar para ele.
 */
@Entity
@Table(name = "group_links")
public class GroupLink implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, length = 60)
    private String slug;

    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(name = "max_participants", nullable = false)
    private int maxParticipants;

    @Column(name = "prepare_at", nullable = false)
    private int prepareAt;

    @Column(name = "switch_at", nullable = false)
    private int switchAt;

    @Column(length = 2000)
    private String description;

    @Column(name = "only_admins", nullable = false)
    private boolean onlyAdmins;

    /** Só administradores editam nome, foto e descrição do grupo. */
    @Column(name = "only_admins_edit", nullable = false)
    private boolean onlyAdminsEdit = true;

    /** Qualquer participante adiciona pessoas e compartilha o convite; senão, só administradores. */
    @Column(name = "members_invite", nullable = false)
    private boolean membersInvite;

    @Column(name = "image_id")
    private UUID imageId;

    @Column(name = "extra_phones", nullable = false, length = 500)
    private String extraPhones = "";

    /** Números da empresa que entram nos grupos novos como participantes. */
    @Column(name = "participant_instance_ids", nullable = false, length = 800)
    private String participantInstanceIds = "";

    /** Se os participantes iniciais viram administradores. */
    @Column(name = "promote_participants", nullable = false)
    private boolean promoteParticipants;

    /** Onde vai o número no nome: "Nome #10" (SUFFIX) ou "#10 Nome" (PREFIX). */
    @Enumerated(EnumType.STRING)
    @Column(name = "number_position", nullable = false, length = 10)
    private NumberPosition numberPosition = NumberPosition.SUFFIX;

    /** Número do primeiro grupo da sequência. */
    @Column(name = "start_seq", nullable = false)
    private int startSeq = 1;

    public enum NumberPosition { PREFIX, SUFFIX }

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "current_group_id")
    private UUID currentGroupId;

    @Column(name = "next_seq", nullable = false)
    private int nextSeq = 1;

    @Column(nullable = false)
    private long clicks;

    @Column(name = "last_error", length = 300)
    private String lastError;

    @Column(name = "last_error_at")
    private Instant lastErrorAt;

    @Column(name = "checked_at")
    private Instant checkedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew = true;

    protected GroupLink() {
    }

    public GroupLink(UUID tenantId, UUID createdBy, String slug, UUID instanceId) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.createdBy = createdBy;
        this.slug = slug;
        this.instanceId = instanceId;
    }

    public void configure(String name, int maxParticipants, int prepareAt, int switchAt, String description,
                          boolean onlyAdmins, boolean onlyAdminsEdit, boolean membersInvite, UUID imageId, List<String> extraPhones,
                          List<UUID> participantInstanceIds, boolean promoteParticipants) {
        this.participantInstanceIds = String.join(",", participantInstanceIds.stream().map(UUID::toString).toList());
        this.promoteParticipants = promoteParticipants;
        this.name = name;
        this.maxParticipants = maxParticipants;
        this.prepareAt = prepareAt;
        this.switchAt = switchAt;
        this.description = description == null || description.isBlank() ? null : description.strip();
        this.onlyAdmins = onlyAdmins;
        this.onlyAdminsEdit = onlyAdminsEdit;
        this.membersInvite = membersInvite;
        this.imageId = imageId;
        this.extraPhones = String.join(",", extraPhones);
    }

    /** Nome do grupo de número {@code seq}: "Nome #02" ou "#02 Nome" (mínimo de 2 dígitos). */
    public String groupName(int seq) {
        String number = "#" + String.format("%02d", seq);
        return numberPosition == NumberPosition.PREFIX ? number + " " + name : name + " " + number;
    }

    /**
     * Define a numeração. O número inicial só vale enquanto nenhum grupo foi criado; depois a
     * sequência continua de onde está.
     */
    public void number(NumberPosition position, int startSeq, boolean hasGroups) {
        this.numberPosition = position;
        if (!hasGroups) {
            this.startSeq = startSeq;
            this.nextSeq = startSeq;
        }
    }

    public void startAfter(int seq) {
        this.nextSeq = Math.max(nextSeq, seq + 1);
    }

    public void pointTo(UUID groupId) {
        this.currentGroupId = groupId;
    }

    public void fail(String error, Instant at) {
        this.lastError = error == null || error.length() <= 300 ? error : error.substring(0, 300);
        this.lastErrorAt = at;
    }

    public void clearError() {
        this.lastError = null;
        this.lastErrorAt = null;
    }

    public void checked(Instant at) {
        this.checkedAt = at;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public void setInstanceId(UUID instanceId) {
        this.instanceId = instanceId;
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

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public UUID getInstanceId() {
        return instanceId;
    }

    public int getMaxParticipants() {
        return maxParticipants;
    }

    public int getPrepareAt() {
        return prepareAt;
    }

    public int getSwitchAt() {
        return switchAt;
    }

    public String getDescription() {
        return description;
    }

    public boolean isOnlyAdmins() {
        return onlyAdmins;
    }

    public boolean isMembersInvite() {
        return membersInvite;
    }

    public boolean isOnlyAdminsEdit() {
        return onlyAdminsEdit;
    }

    public UUID getImageId() {
        return imageId;
    }

    public List<String> getExtraPhones() {
        return extraPhones.isBlank() ? List.of() : Arrays.asList(extraPhones.split(","));
    }

    public List<UUID> getParticipantInstanceIds() {
        return participantInstanceIds.isBlank() ? List.of()
                : Arrays.stream(participantInstanceIds.split(",")).map(UUID::fromString).toList();
    }

    public boolean isPromoteParticipants() {
        return promoteParticipants;
    }

    public NumberPosition getNumberPosition() {
        return numberPosition;
    }

    public int getStartSeq() {
        return startSeq;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public UUID getCurrentGroupId() {
        return currentGroupId;
    }

    public int getNextSeq() {
        return nextSeq;
    }

    public long getClicks() {
        return clicks;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getLastErrorAt() {
        return lastErrorAt;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
