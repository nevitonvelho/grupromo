package com.grupix.campaign.dto;

import com.grupix.campaign.CampaignStatus;
import com.grupix.campaign.PublicationStatus;
import com.grupix.campaign.ScheduleType;
import com.grupix.whatsapp.InstanceStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class CampaignDtos {

    private CampaignDtos() {
    }

    public record CampaignRequest(
            @NotBlank(message = "Informe um nome") @Size(max = 80, message = "Use no máximo 80 caracteres") String name,
            List<UUID> offerIds,
            @Size(max = 200, message = "Use no máximo 200 grupos") List<UUID> groupIds,
            @Size(max = 20, message = "Use no máximo 20 links") List<UUID> linkIds,
            @Size(max = 20) List<UUID> instanceIds,
            UUID templateId,
            @Size(max = 2000, message = "Use no máximo 2000 caracteres")
            String messageBody,
            @NotNull(message = "Escolha quando publicar") ScheduleType scheduleType,
            Instant startAt,
            @Min(value = 30, message = "O intervalo mínimo entre execuções é de 30 minutos")
            @Max(value = 10080, message = "O intervalo máximo entre execuções é de 7 dias") Integer repeatEveryMinutes,
            Instant endAt,
            LocalTime windowStart,
            LocalTime windowEnd,
            @NotNull(message = "Informe o intervalo entre mensagens")
            @Max(value = 3600, message = "Use no máximo 1 hora entre mensagens") Integer intervalSeconds,
            /* Só clonagem: grupos acompanhados. Nela, offersPerRun é o máximo de produtos por hora. */
            @Size(max = 50, message = "Acompanhe no máximo 50 grupos") List<UUID> sourceGroupIds,
            /* Total de ofertas por rodada (padrão: 10) e as fixadas, que repetem em rodízio; só nas recorrentes. */
            @Min(value = 1, message = "Publique ao menos 1 oferta por rodada")
            @Max(value = 100, message = "Use no máximo 100 ofertas por rodada") Integer offersPerRun,
            List<UUID> pinnedOfferIds,
            /* Fixadas por rodada, dentro do total (padrão: 2), e a cada quantas rodadas aparecem (padrão: 1). */
            @Min(value = 1, message = "Mostre ao menos 1 fixada por rodada")
            @Max(value = 100, message = "Use no máximo 100 fixadas por rodada") Integer pinnedPerRun,
            @Min(value = 1, message = "Use ao menos 1 rodada")
            @Max(value = 100, message = "Use no máximo 100 rodadas") Integer pinnedEveryRuns,
            /* Sortido (padrão: sim): espalha produtos parecidos e ofertas da mesma loja. */
            Boolean mixOffers,
            /* Salvar sem publicar: aceita a campanha incompleta, exceto o nome. */
            boolean draft) {

        public CampaignRequest {
            offerIds = offerIds == null ? List.of() : offerIds;
            groupIds = groupIds == null ? List.of() : groupIds;
            linkIds = linkIds == null ? List.of() : linkIds;
            sourceGroupIds = sourceGroupIds == null ? List.of() : sourceGroupIds;
            offersPerRun = offersPerRun == null ? 10 : offersPerRun;
            pinnedPerRun = pinnedPerRun == null ? 2 : pinnedPerRun;
            pinnedEveryRuns = pinnedEveryRuns == null ? 1 : pinnedEveryRuns;
            mixOffers = mixOffers == null || mixOffers;
            pinnedOfferIds = pinnedOfferIds == null ? List.of() : pinnedOfferIds;
            instanceIds = instanceIds == null ? List.of() : instanceIds;
            messageBody = messageBody == null ? "" : messageBody;
        }
    }

    public record Stats(long pending, long processing, long sent, long failed, long cancelled) {

        public static final Stats EMPTY = new Stats(0, 0, 0, 0, 0);
    }

    public record CampaignSummary(UUID id, String name, CampaignStatus status, String pauseReason,
                                  ScheduleType scheduleType, Instant startAt, Integer repeatEveryMinutes, Instant endAt,
                                  LocalTime windowStart, LocalTime windowEnd, int intervalSeconds, Instant nextRunAt,
                                  Instant lastRunAt, int runCount, int offersCount, int groupsCount, int linksCount, int instancesCount,
                                  Stats stats, boolean editable, boolean acceptsOffers, Instant createdAt,
                                  List<TargetRef> targets, Integer offersPerRun, int pinnedCount, int pinnedPerRun,
                                  int pinnedEveryRuns, boolean mixOffers, int sourcesCount) {
    }

    /** Grupo que recebe a campanha, sem repetição: escolhido diretamente e/ou vindo dos links ({@code links}). */
    public record TargetRef(UUID id, String name, Integer participantsCount, boolean active, boolean direct,
                            List<String> links) {
    }

    /** Inclui uma oferta numa campanha em andamento (vale a partir da próxima execução). */
    public record AddOfferRequest(@jakarta.validation.constraints.NotNull(message = "Informe a oferta") UUID offerId) {
    }

    public record NamedRef(UUID id, String name) {
    }

    public record OfferRef(UUID id, String name, UUID imageId, java.time.Instant priceCheckedAt, boolean linked,
                           boolean active, /* produto que acabou na loja */ String unavailableReason, /* repete em rodízio */ boolean pinned, /* último envio por esta campanha */ Instant lastSentAt) {
    }

    public record InstanceRef(UUID id, String name, String phoneNumber, InstanceStatus status) {
    }

    public record CampaignDetail(CampaignSummary summary, UUID templateId, String messageBody, List<OfferRef> offers,
                                 List<NamedRef> groups, List<NamedRef> links, List<InstanceRef> instances,
                                 /* grupos acompanhados (clonagem) */ List<NamedRef> sources,
                                 /* ofertas da rodada atual ou da próxima, na ordem de envio */ List<UUID> upcomingOfferIds) {
    }

    public record CampaignPage(List<CampaignSummary> items, long total, int page, int size) {
    }

    public record PublicationResponse(UUID id, UUID campaignId, String campaignName, int runNumber, UUID offerId,
                                      String offerTitle, UUID offerImageId, UUID groupId, String groupName, UUID instanceId,
                                      String instanceName, PublicationStatus status, Instant dueAt, Instant sentAt,
                                      int attempts, String errorMessage, Instant createdAt, Instant updatedAt) {
    }

    /** {@code counts}: totais por situação com os mesmos filtros, exceto o de situação. */
    public record PublicationPage(List<PublicationResponse> items, long total, int page, int size,
                                  java.util.Map<PublicationStatus, Long> counts) {
    }

    /** Limites vigentes, exibidos na criação da campanha. */
    public record PublishingLimits(int minIntervalSeconds, int maxPerHour, int maxPerDay, long repeatGuardHours,
                                   int maxAttempts, String zone) {
    }
}
