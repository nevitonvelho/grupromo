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
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

/** Grupo do WhatsApp sincronizado para uma empresa. Os números que publicam nele ficam em {@link GroupSender}. */
@Entity
@Table(name = "whatsapp_groups")
@DynamicUpdate // sincronização, rotação e aplicação de configurações alteram colunas diferentes ao mesmo tempo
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

    /** Sequência de link de convite a que o grupo pertence (null = grupo avulso). */
    @Column(name = "link_id")
    private UUID linkId;

    @Column(name = "link_seq")
    private Integer linkSeq;

    @Enumerated(EnumType.STRING)
    @Column(name = "link_state", length = 20)
    private LinkState linkState;

    @Column(name = "invite_code", length = 100)
    private String inviteCode;

    /** Configurações do link a aplicar neste grupo no WhatsApp, separadas por vírgula (vazio = nada pendente). */
    @Column(name = "pending_settings", nullable = false, length = 100)
    private String pendingSettings = "";

    /** Aumenta a cada pedido: identifica se houve outro enquanto o worker aplicava o anterior. */
    @Column(name = "settings_version", nullable = false)
    private int settingsVersion;

    @Column(name = "settings_attempts", nullable = false)
    private int settingsAttempts;

    @Column(name = "settings_next_at")
    private Instant settingsNextAt;

    @Column(name = "settings_error", length = 300)
    private String settingsError;

    /** Situação do grupo na sequência: preparado (vazio, aguardando), atual (destino do link) ou cheio. */
    public enum LinkState { PREPARED, CURRENT, FULL }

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

    public void joinLink(UUID linkId, int seq, LinkState state, String inviteCode) {
        this.linkId = linkId;
        this.linkSeq = seq;
        this.linkState = state;
        this.inviteCode = inviteCode;
    }

    /** Sai da sequência (link excluído); o grupo continua como grupo avulso. */
    public void leaveLink() {
        this.linkId = null;
        this.linkSeq = null;
        this.linkState = null;
        this.settingsVersion++;
        this.settingsError = null;
        clearPending();
    }

    /** Pede ao worker que aplique configurações do link neste grupo (soma às já pendentes). */
    public void requestSettings(Collection<GroupSetting> settings, Instant at) {
        EnumSet<GroupSetting> all = EnumSet.noneOf(GroupSetting.class);
        all.addAll(getPendingSettings());
        all.addAll(settings);
        if (all.isEmpty()) {
            return;
        }
        setPending(all);
        this.settingsVersion++;
        this.settingsAttempts = 0;
        this.settingsNextAt = at;
        this.settingsError = null;
    }

    public void postponeSettings(String reason, Instant nextAt) {
        this.settingsError = reason;
        this.settingsNextAt = nextAt;
    }

    public void settingApplied(GroupSetting setting) {
        List<GroupSetting> left = getPendingSettings().stream().filter(x -> x != setting).toList();
        setPending(left);
        if (left.isEmpty()) {
            clearPending();
            this.settingsError = null;
        }
    }

    /** Agenda nova tentativa, com espera crescente; desiste ao atingir {@code maxAttempts}. */
    public void settingsFailed(String error, int maxAttempts, Instant now, Duration wait) {
        this.settingsError = error.length() > 300 ? error.substring(0, 300) : error;
        this.settingsAttempts++;
        if (settingsAttempts >= maxAttempts) {
            clearPending();
        } else {
            this.settingsNextAt = now.plus(wait.multipliedBy(settingsAttempts));
        }
    }

    private void setPending(Collection<GroupSetting> settings) {
        this.pendingSettings = settings.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    private void clearPending() {
        this.pendingSettings = "";
        this.settingsAttempts = 0;
        this.settingsNextAt = null;
    }

    public List<GroupSetting> getPendingSettings() {
        return pendingSettings.isBlank() ? List.of()
                : Arrays.stream(pendingSettings.split(",")).map(GroupSetting::valueOf).toList();
    }

    public int getSettingsVersion() {
        return settingsVersion;
    }

    public String getSettingsError() {
        return settingsError;
    }

    public void setLinkState(LinkState state) {
        this.linkState = state;
    }

    public void setInviteCode(String inviteCode) {
        this.inviteCode = inviteCode;
    }

    public UUID getLinkId() {
        return linkId;
    }

    public Integer getLinkSeq() {
        return linkSeq;
    }

    public LinkState getLinkState() {
        return linkState;
    }

    public String getInviteCode() {
        return inviteCode;
    }
}
