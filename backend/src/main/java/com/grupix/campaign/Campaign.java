package com.grupix.campaign;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

/** Campanha: ofertas × grupos, publicadas pelos números autorizados, uma vez ou de forma recorrente. */
@Entity
@Table(name = "campaigns")
public class Campaign implements Persistable<UUID> {

    private static final Duration END_TOLERANCE = Duration.ofMinutes(1);

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 80)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampaignStatus status = CampaignStatus.ACTIVE;

    @Column(name = "pause_reason", length = 200)
    private String pauseReason;

    @Column(name = "template_id")
    private UUID templateId;

    @Column(name = "message_body", nullable = false, length = 2000)
    private String messageBody;

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_type", nullable = false, length = 20)
    private ScheduleType scheduleType;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "repeat_every_minutes")
    private Integer repeatEveryMinutes;

    @Column(name = "end_at")
    private Instant endAt;

    @Column(name = "window_start")
    private LocalTime windowStart;

    @Column(name = "window_end")
    private LocalTime windowEnd;

    @Column(name = "interval_seconds", nullable = false)
    private int intervalSeconds;

    /** Recorrentes: total de ofertas em cada rodada, incluindo as fixadas. Clonagem: máximo de produtos por hora. */
    @Column(name = "offers_per_run")
    private Integer offersPerRun;

    /** Fixadas por rodada, em rodízio. */
    @Column(name = "pinned_per_run", nullable = false)
    private int pinnedPerRun = 2;

    /** As fixadas aparecem a cada tantas rodadas (1 = em todas). */
    @Column(name = "pinned_every_runs", nullable = false)
    private int pinnedEveryRuns = 1;

    /** Sortido: espalha produtos parecidos e ofertas da mesma loja. */
    @Column(name = "mix_offers", nullable = false)
    private boolean mixOffers = true;

    @Column(name = "next_run_at")
    private Instant nextRunAt;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "run_count", nullable = false)
    private int runCount;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_offers", joinColumns = @JoinColumn(name = "campaign_id"))
    @OrderColumn(name = "position")
    @Column(name = "offer_id")
    private List<UUID> offerIds = new ArrayList<>();

    /** Repetem em rodízio nas rodadas, mesmo que já tenham saído há pouco. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_pinned_offers", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "offer_id")
    private Set<UUID> pinnedOfferIds = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_groups", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "group_id")
    private Set<UUID> groupIds = new LinkedHashSet<>();

    /** Sequências de grupos (links de convite): grupos novos da sequência entram automaticamente. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_links", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "link_id")
    private Set<UUID> linkIds = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_instances", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "instance_id")
    private Set<UUID> instanceIds = new LinkedHashSet<>();

    /** Grupos acompanhados (só clonagem). */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "campaign_sources", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "group_id")
    private Set<UUID> sourceGroupIds = new LinkedHashSet<>();

    @Transient
    private boolean isNew = true;

    protected Campaign() {
    }

    public Campaign(UUID tenantId, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.createdBy = createdBy;
    }

    /** Define (ou redefine) o conteúdo e o agendamento; a próxima execução passa a ser o início. */
    public void configure(String name, List<UUID> offerIds, Set<UUID> groupIds, Set<UUID> linkIds, Set<UUID> instanceIds,
                          UUID templateId,
                          String messageBody, ScheduleType type, Instant startAt, Integer repeatEveryMinutes,
                          Instant endAt, LocalTime windowStart, LocalTime windowEnd, int intervalSeconds) {
        this.name = name;
        this.offerIds.clear();
        this.offerIds.addAll(offerIds);
        this.groupIds.clear();
        this.groupIds.addAll(groupIds);
        this.linkIds.clear();
        this.linkIds.addAll(linkIds);
        this.instanceIds.clear();
        this.instanceIds.addAll(instanceIds);
        this.templateId = templateId;
        this.messageBody = messageBody;
        this.scheduleType = type;
        this.startAt = startAt;
        this.repeatEveryMinutes = type == ScheduleType.RECURRING ? repeatEveryMinutes : null;
        this.endAt = type == ScheduleType.RECURRING ? endAt : null;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.intervalSeconds = intervalSeconds;
        this.nextRunAt = startAt;
    }

    /** Clonagem: grupos acompanhados e máximo de produtos por hora. Não tem próxima execução. */
    public void configureClone(Set<UUID> sources, int maxPerHour) {
        this.sourceGroupIds.clear();
        this.sourceGroupIds.addAll(sources);
        this.offersPerRun = maxPerHour;
        this.nextRunAt = null;
    }

    public void setMixOffers(boolean mixOffers) {
        this.mixOffers = mixOffers;
    }

    /** Define as rodadas; só valem para campanhas recorrentes e para ofertas da própria campanha. */
    public void configureRounds(int offersPerRun, Set<UUID> pinned, int pinnedPerRun, int pinnedEveryRuns) {
        this.pinnedPerRun = pinnedPerRun;
        this.pinnedEveryRuns = pinnedEveryRuns;
        boolean recurring = scheduleType == ScheduleType.RECURRING;
        this.offersPerRun = recurring ? offersPerRun : null;
        this.pinnedOfferIds.clear();
        if (recurring) {
            pinned.stream().filter(offerIds::contains).forEach(pinnedOfferIds::add);
        }
    }

    /** A rodada terminou: a espera até a próxima conta a partir de agora. */
    public void roundFinished(Instant now, ZoneId zone) {
        Instant next = window(zone).nextOpening(now.plus(Duration.ofMinutes(repeatEveryMinutes)));
        nextRunAt = endAt != null && next.isAfter(endAt) ? null : next;
    }

    /** Acrescenta uma oferta ao fim da lista (entra a partir da próxima execução). */
    public void addOffer(UUID offerId) {
        if (!offerIds.contains(offerId)) {
            offerIds.add(offerId);
        }
    }

    public SendWindow window(ZoneId zone) {
        return new SendWindow(windowStart, windowEnd, zone);
    }

    /**
     * Registra uma execução e calcula a próxima. Execuções perdidas (ex.: servidor parado) não são
     * recuperadas em sequência: a próxima é a primeira ocorrência futura.
     */
    public void registerRun(Instant now, ZoneId zone) {
        runCount++;
        lastRunAt = now;
        advance(now, zone);
    }

    /** Avança para a próxima ocorrência sem executar (execução pulada). */
    public void advance(Instant now, ZoneId zone) {
        if (scheduleType != ScheduleType.RECURRING) {
            nextRunAt = null;
            return;
        }
        Duration step = Duration.ofMinutes(repeatEveryMinutes);
        Instant next = nextRunAt == null ? now : nextRunAt;
        while (!next.isAfter(now)) {
            next = next.plus(step);
        }
        next = window(zone).nextOpening(next);
        nextRunAt = endAt != null && next.isAfter(endAt) ? null : next;
    }

    /**
     * Próxima execução ao editar uma campanha recorrente já iniciada sem mudar o início: se a repetição e
     * a janela não mudaram, é a que já estava marcada; senão, é recalculada a partir da última execução.
     */
    Instant nextRunKeepingRhythm(Instant now, int repeatEveryMinutes, SendWindow window) {
        if (Objects.equals(this.repeatEveryMinutes, repeatEveryMinutes) && window(window.zone()).equals(window)) {
            return nextRunAt;
        }
        Duration step = Duration.ofMinutes(repeatEveryMinutes);
        Instant next = lastRunAt.truncatedTo(ChronoUnit.MINUTES).plus(step);
        while (!next.isAfter(now)) {
            next = next.plus(step);
        }
        return window.nextOpening(next);
    }

    /** O término já passou no instante informado (com folga para o atraso normal do agendador). */
    public boolean endsBefore(Instant at) {
        return endAt != null && at.isAfter(endAt.plus(END_TOLERANCE));
    }

    /** Não há mais execuções; a campanha é concluída quando as publicações em aberto terminarem. */
    public void endSchedule() {
        this.nextRunAt = null;
    }

    public void postponeTo(Instant at) {
        this.nextRunAt = at;
    }

    /** Guarda sem publicar: não tem próxima execução. */
    public void saveAsDraft() {
        this.status = CampaignStatus.DRAFT;
        this.nextRunAt = null;
    }

    /** Publica um rascunho já configurado. */
    public void publish() {
        this.status = CampaignStatus.ACTIVE;
    }

    public void pause(String reason) {
        this.status = CampaignStatus.PAUSED;
        this.pauseReason = reason;
    }

    public void resume(Instant now, ZoneId zone) {
        this.status = CampaignStatus.ACTIVE;
        this.pauseReason = null;
        if (nextRunAt != null && nextRunAt.isBefore(now) && scheduleType == ScheduleType.RECURRING) {
            // Execuções que caíram durante a pausa não são feitas em sequência.
            advance(now, zone);
        }
    }

    public void cancel() {
        this.status = CampaignStatus.CANCELLED;
        this.nextRunAt = null;
    }

    public void complete() {
        this.status = CampaignStatus.COMPLETED;
        this.nextRunAt = null;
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

    public CampaignStatus getStatus() {
        return status;
    }

    public String getPauseReason() {
        return pauseReason;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public String getMessageBody() {
        return messageBody;
    }

    public ScheduleType getScheduleType() {
        return scheduleType;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Integer getRepeatEveryMinutes() {
        return repeatEveryMinutes;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public LocalTime getWindowStart() {
        return windowStart;
    }

    public LocalTime getWindowEnd() {
        return windowEnd;
    }

    public int getIntervalSeconds() {
        return intervalSeconds;
    }

    public int getPinnedPerRun() {
        return pinnedPerRun;
    }

    public int getPinnedEveryRuns() {
        return pinnedEveryRuns;
    }

    public boolean isMixOffers() {
        return mixOffers;
    }

    public Integer getOffersPerRun() {
        return offersPerRun;
    }

    public Set<UUID> getPinnedOfferIds() {
        return pinnedOfferIds;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public int getRunCount() {
        return runCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<UUID> getOfferIds() {
        // Ofertas excluídas do cadastro deixam posições vazias na lista.
        return offerIds.stream().filter(Objects::nonNull).toList();
    }

    public Set<UUID> getGroupIds() {
        return groupIds;
    }

    public Set<UUID> getSourceGroupIds() {
        return sourceGroupIds;
    }

    public Set<UUID> getLinkIds() {
        return linkIds;
    }

    public Set<UUID> getInstanceIds() {
        return instanceIds;
    }
}
