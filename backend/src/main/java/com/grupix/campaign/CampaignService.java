package com.grupix.campaign;

import com.grupix.audit.AuditService;
import com.grupix.campaign.dto.CampaignDtos.CampaignDetail;
import com.grupix.campaign.dto.CampaignDtos.CampaignPage;
import com.grupix.campaign.dto.CampaignDtos.CampaignRequest;
import com.grupix.campaign.dto.CampaignDtos.CampaignSummary;
import com.grupix.campaign.dto.CampaignDtos.InstanceRef;
import com.grupix.campaign.dto.CampaignDtos.NamedRef;
import com.grupix.campaign.dto.CampaignDtos.OfferRef;
import com.grupix.campaign.dto.CampaignDtos.PublishingLimits;
import com.grupix.campaign.dto.CampaignDtos.Stats;
import com.grupix.campaign.dto.CampaignDtos.TargetRef;
import com.grupix.campaign.worker.RoundSelector;
import com.grupix.group.GroupSender;
import com.grupix.group.GroupSenderRepository;
import com.grupix.group.SenderStatus;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.grouplink.GroupLink;
import com.grupix.grouplink.GroupLinkRepository;
import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferRepository;
import com.grupix.offer.OfferStatus;
import com.grupix.shared.error.BusinessException;
import com.grupix.store.StoreIntegrationService;
import com.grupix.template.MessageRenderer;
import com.grupix.template.MessageTemplateRepository;
import com.grupix.template.TemplateService;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Campanhas da empresa: criação com validações de autorização e antispam, edição, pausa, retomada e cancelamento. */
@Service
public class CampaignService {

    private final CampaignRepository campaigns;
    private final PublicationRepository publications;
    private final OfferRepository offers;
    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final WhatsAppInstanceRepository instances;
    private final MessageTemplateRepository templates;
    private final GroupLinkRepository links;
    private final CampaignStateService state;
    private final AuditService audit;
    private final PublishingProperties props;
    private final RoundSelector rounds;
    private final StoreIntegrationService stores;

    public CampaignService(CampaignRepository campaigns, PublicationRepository publications, OfferRepository offers,
                           WhatsAppGroupRepository groups, GroupSenderRepository senders,
                           WhatsAppInstanceRepository instances, MessageTemplateRepository templates,
                           GroupLinkRepository links, CampaignStateService state, AuditService audit,
                           PublishingProperties props, RoundSelector rounds, StoreIntegrationService stores) {
        this.stores = stores;
        this.rounds = rounds;
        this.links = links;
        this.campaigns = campaigns;
        this.publications = publications;
        this.offers = offers;
        this.groups = groups;
        this.senders = senders;
        this.instances = instances;
        this.templates = templates;
        this.state = state;
        this.audit = audit;
        this.props = props;
    }

    public enum View { ALL, SCHEDULED }

    public PublishingLimits limits() {
        return new PublishingLimits((int) props.minInterval().toSeconds(), props.maxPerHour(), props.maxPerDay(),
                props.repeatGuard().toHours(), props.maxAttempts(), props.zone().getId());
    }

    @Transactional(readOnly = true)
    public CampaignPage list(UUID tenantId, View view, CampaignStatus status, String search, int page, int size) {
        Specification<Campaign> spec = (root, q, cb) -> cb.equal(root.get("tenantId"), tenantId);
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.strip().toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\'));
        }
        Sort sort;
        if (view == View.SCHEDULED) {
            spec = spec.and((root, q, cb) -> cb.and(cb.isNotNull(root.get("nextRunAt")),
                    root.get("status").in(CampaignStatus.ACTIVE, CampaignStatus.PAUSED)));
            sort = Sort.by(Sort.Order.asc("nextRunAt"), Sort.Order.asc("id"));
        } else {
            sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        }
        Page<Campaign> result = campaigns.findAll(spec, PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100), sort));
        Map<UUID, Stats> stats = stats(result.getContent().stream().map(Campaign::getId).toList());
        Map<UUID, List<TargetRef>> targets = targets(tenantId, result.getContent());
        return new CampaignPage(result.getContent().stream()
                .map(c -> summary(c, stats.getOrDefault(c.getId(), Stats.EMPTY), targets.get(c.getId()))).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize());
    }

    @Transactional(readOnly = true)
    public CampaignDetail get(UUID tenantId, UUID id) {
        Campaign c = find(tenantId, id);
        Map<UUID, Offer> offerById = offers.findAllById(c.getOfferIds()).stream()
                .collect(Collectors.toMap(Offer::getId, Function.identity()));
        Map<UUID, Instant> lastSent = publications.findLastSentByOffer(id).stream()
                .collect(Collectors.toMap(x -> (UUID) x[0], x -> (Instant) x[1]));
        List<OfferRef> offerRefs = c.getOfferIds().stream().filter(offerById::containsKey)
                .map(o -> new OfferRef(o, offerById.get(o).getTitle(), offerById.get(o).getImageId(),
                        offerById.get(o).getPriceCheckedAt(), offerById.get(o).getSourceUrl() != null,
                        offerById.get(o).getStatus() == OfferStatus.ACTIVE,
                        offerById.get(o).getUnavailableReason(), c.getPinnedOfferIds().contains(o),
                        lastSent.get(o))).toList();
        List<NamedRef> groupRefs = groupRefs(c.getGroupIds());
        List<NamedRef> linkRefs = links.findAllByTenantIdAndIdIn(tenantId, c.getLinkIds()).stream()
                .map(l -> new NamedRef(l.getId(), l.getName())).toList();
        List<InstanceRef> instanceRefs = instances.findAllById(c.getInstanceIds()).stream()
                .map(i -> new InstanceRef(i.getId(), i.getDisplayName(), i.getPhoneNumber(), i.getStatus())).toList();
        return new CampaignDetail(summary(c, stats(List.of(id)).getOrDefault(id, Stats.EMPTY),
                targets(tenantId, List.of(c)).get(id)), c.getTemplateId(),
                c.getMessageBody(), offerRefs, groupRefs, linkRefs, instanceRefs, groupRefs(c.getSourceGroupIds()),
                rounds.upcoming(c, offerById, Instant.now()));
    }

    private List<NamedRef> groupRefs(Set<UUID> ids) {
        return groups.findAllById(ids).stream().map(g -> new NamedRef(g.getId(), g.getName()))
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name())).toList();
    }

    @Transactional
    public CampaignDetail create(UUID tenantId, UUID userId, CampaignRequest r) {
        Campaign c = new Campaign(tenantId, userId);
        configure(tenantId, c, r, Instant.now());
        campaigns.save(c);
        audit.record(tenantId, userId, "CAMPAIGN_CREATED", "campaign", c.getId(),
                Map.of("name", c.getName(), "schedule", c.getScheduleType().name(), "status", c.getStatus().name()));
        return get(tenantId, c.getId());
    }

    /**
     * Edita uma campanha que ainda vai executar. O que já foi enviado não muda. Se houver uma execução em
     * andamento, as publicações pendentes de ofertas e grupos retirados são canceladas, e as demais saem com
     * o texto e os números novos; ofertas e grupos incluídos entram na próxima execução.
     */
    @Transactional
    public CampaignDetail update(UUID tenantId, UUID userId, UUID id, CampaignRequest r) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (!isEditable(c)) {
            throw new BusinessException(HttpStatus.CONFLICT, "campaign-not-editable",
                    "Esta campanha não tem mais execuções e não pode ser editada. Crie uma nova campanha.");
        }
        boolean wasDraft = c.getStatus() == CampaignStatus.DRAFT;
        if (r.draft() && !wasDraft) {
            throw invalidState("Esta campanha já foi publicada e não volta a ser rascunho. Para interromper, pause-a.");
        }
        configure(tenantId, c, r, Instant.now());
        if (wasDraft && !r.draft()) {
            c.publish();
            audit.record(tenantId, userId, "CAMPAIGN_PUBLISHED", "campaign", id, Map.of("name", c.getName()));
        }
        int cancelled = c.getRunCount() == 0 ? 0 : cancelRemoved(c);
        audit.record(tenantId, userId, "CAMPAIGN_UPDATED", "campaign", id,
                Map.of("name", c.getName(), "pendingCancelled", cancelled));
        return get(tenantId, id);
    }

    /** Exclui um rascunho (nunca publicou, então não há histórico a preservar). */
    @Transactional
    public void deleteDraft(UUID tenantId, UUID userId, UUID id) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (c.getStatus() != CampaignStatus.DRAFT) {
            throw invalidState("Só rascunhos podem ser excluídos. Cancele a campanha para encerrá-la.");
        }
        campaigns.delete(c);
        audit.record(tenantId, userId, "CAMPAIGN_DRAFT_DELETED", "campaign", id, Map.of("name", c.getName()));
    }

    /**
     * Inclui uma oferta numa campanha ativa ou pausada. As execuções já feitas não mudam; a oferta entra
     * a partir da próxima execução. Incluir de novo a mesma oferta não duplica.
     */
    @Transactional
    public CampaignDetail addOffer(UUID tenantId, UUID userId, UUID id, UUID offerId) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (!hasFutureRuns(c)) {
            throw invalidState("Esta campanha não tem mais execuções. Escolha outra ou crie uma nova.");
        }
        Offer offer = offers.findById(offerId).filter(o -> o.getTenantId().equals(tenantId))
                .orElseThrow(() -> notFound("Oferta não encontrada."));
        if (offer.getStatus() != OfferStatus.ACTIVE) {
            throw unprocessable("offer-inactive", "Ofertas inativas não podem entrar em campanhas.");
        }
        if (!c.getOfferIds().contains(offerId)) {
            c.addOffer(offerId);
            audit.record(tenantId, userId, "CAMPAIGN_OFFER_ADDED", "campaign", id,
                    Map.of("offerId", offerId.toString()));
        }
        return get(tenantId, id);
    }

    @Transactional
    public CampaignDetail pause(UUID tenantId, UUID userId, UUID id) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (c.getStatus() != CampaignStatus.ACTIVE) {
            throw invalidState("Só campanhas ativas podem ser pausadas.");
        }
        c.pause(null);
        audit.record(tenantId, userId, "CAMPAIGN_PAUSED", "campaign", id, null);
        return get(tenantId, id);
    }

    @Transactional
    public CampaignDetail resume(UUID tenantId, UUID userId, UUID id) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (c.getStatus() != CampaignStatus.PAUSED) {
            throw invalidState("Só campanhas pausadas podem ser retomadas.");
        }
        if (c.getNextRunAt() != null && c.getOfferIds().isEmpty()) {
            throw offersRequired();
        }
        instances.findAllById(c.getInstanceIds()).stream()
                .filter(i -> i.getStatus() == InstanceStatus.RESTRICTED).findFirst()
                .ifPresent(i -> {
                    throw new BusinessException(HttpStatus.CONFLICT, "instance-restricted",
                            "O número “" + i.getDisplayName() + "” continua restringido pelo WhatsApp. "
                                    + "Resolva a restrição (ou exclua o número) antes de retomar.");
                });
        c.resume(Instant.now(), props.zone());
        audit.record(tenantId, userId, "CAMPAIGN_RESUMED", "campaign", id, null);
        state.completeIfFinished(id);
        return get(tenantId, id);
    }

    @Transactional
    public CampaignDetail cancel(UUID tenantId, UUID userId, UUID id) {
        Campaign c = campaigns.findForUpdate(id, tenantId).orElseThrow(CampaignService::notFound);
        if (c.getStatus() != CampaignStatus.ACTIVE && c.getStatus() != CampaignStatus.PAUSED) {
            throw invalidState("Esta campanha já terminou.");
        }
        c.cancel();
        int cancelled = publications.cancelPending(id, "Campanha cancelada.");
        audit.record(tenantId, userId, "CAMPAIGN_CANCELLED", "campaign", id, Map.of("pendingCancelled", cancelled));
        return get(tenantId, id);
    }

    private int cancelRemoved(Campaign c) {
        Set<UUID> targets = new LinkedHashSet<>(c.getGroupIds());
        if (!c.getLinkIds().isEmpty()) {
            groups.findPublishableInLinks(c.getLinkIds()).forEach(g -> targets.add(g.getId()));
        }
        if (c.getScheduleType() == ScheduleType.CLONE) {
            return publications.cancelPendingOutsideGroups(c.getId(), targets, "O grupo foi retirado da clonagem.");
        }
        return publications.cancelPendingOutside(c.getId(), List.copyOf(c.getOfferIds()), targets,
                "A oferta ou o grupo foi retirado da campanha.");
    }

    /** Valida e aplica. Rascunho aceita o que estiver faltando, mas só com itens da própria empresa. */
    private void configure(UUID tenantId, Campaign c, CampaignRequest r, Instant now) {
        boolean draft = r.draft();
        List<UUID> offerIds = List.copyOf(new LinkedHashSet<>(r.offerIds()));
        Set<UUID> groupIds = new LinkedHashSet<>(r.groupIds() == null ? List.of() : r.groupIds());
        Set<UUID> linkIds = new LinkedHashSet<>(r.linkIds() == null ? List.of() : r.linkIds());
        if (!draft && groupIds.isEmpty() && linkIds.isEmpty()) {
            throw unprocessable("groups-required", "Escolha ao menos um grupo ou link de grupos.");
        }
        Set<UUID> instanceIds = new LinkedHashSet<>(r.instanceIds());
        boolean clone = r.scheduleType() == ScheduleType.CLONE;
        if (c.getScheduleType() != null && c.getStatus() != CampaignStatus.DRAFT
                && clone != (c.getScheduleType() == ScheduleType.CLONE)) {
            throw invalidState("Uma campanha publicada não vira clonagem, nem o contrário. Crie outra.");
        }
        Set<UUID> sources = clone ? new LinkedHashSet<>(r.sourceGroupIds()) : Set.of();
        if (clone) {
            offerIds = List.of();
            validateSources(tenantId, sources, groupIds, linkIds, draft);
        } else if (!draft && offerIds.isEmpty()) {
            throw offersRequired();
        }
        if (!draft && instanceIds.isEmpty()) {
            throw unprocessable("instances-required", "Escolha ao menos um número.");
        }
        if (!draft && r.messageBody().isBlank()) {
            throw unprocessable("message-empty", "Escreva o texto da mensagem.");
        }

        // Ofertas: da empresa e ativas.
        Map<UUID, Offer> offerById = offers.findAllById(offerIds).stream()
                .filter(o -> o.getTenantId().equals(tenantId))
                .collect(Collectors.toMap(Offer::getId, Function.identity()));
        if (offerById.size() != offerIds.size()) {
            throw notFound("Oferta não encontrada.");
        }
        List<String> inactive = offerById.values().stream().filter(o -> o.getStatus() != OfferStatus.ACTIVE)
                .map(Offer::getTitle).toList();
        if (!draft && !inactive.isEmpty()) {
            throw unprocessable("offer-inactive", "Ofertas inativas não podem entrar em campanhas: " + names(inactive));
        }

        // Números: da empresa e não restringidos.
        Map<UUID, WhatsAppInstance> instanceById = instances.findAllById(instanceIds).stream()
                .filter(i -> i.getTenantId().equals(tenantId))
                .collect(Collectors.toMap(WhatsAppInstance::getId, Function.identity()));
        if (instanceById.size() != instanceIds.size()) {
            throw notFound("Número não encontrado.");
        }
        List<String> restricted = instanceById.values().stream().filter(i -> i.getStatus() == InstanceStatus.RESTRICTED)
                .map(WhatsAppInstance::getDisplayName).toList();
        if (!draft && !restricted.isEmpty()) {
            throw unprocessable("instance-restricted", "Números restringidos pelo WhatsApp não podem publicar: "
                    + names(restricted));
        }

        // Grupos: da empresa, ativos para publicações e com ao menos um número escolhido autorizado.
        List<WhatsAppGroup> groupList = groups.findAllByTenantIdAndIdIn(tenantId, groupIds);
        if (groupList.size() != groupIds.size()) {
            throw notFound("Grupo não encontrado.");
        }
        List<String> disabled = groupList.stream().filter(g -> !g.isActive()).map(WhatsAppGroup::getName).toList();
        if (!draft && !disabled.isEmpty()) {
            throw unprocessable("group-inactive", "Ative estes grupos para publicações na tela Grupos: " + names(disabled));
        }
        Map<UUID, List<GroupSender>> sendersByGroup = senders.findAllByTenantIdAndGroupIdIn(tenantId, groupIds).stream()
                .collect(Collectors.groupingBy(GroupSender::getGroupId));
        List<String> unreachable = new ArrayList<>();
        for (WhatsAppGroup g : groupList) {
            boolean ok = sendersByGroup.getOrDefault(g.getId(), List.of()).stream().anyMatch(s ->
                    instanceIds.contains(s.getInstanceId()) && canPublish(s, g));
            if (!ok) {
                unreachable.add(g.getName());
            }
        }
        if (!draft && !unreachable.isEmpty()) {
            throw unprocessable("group-without-sender",
                    "Nenhum dos números escolhidos pode publicar nestes grupos: " + names(unreachable));
        }

        // Links (sequências): da empresa, ativos e com um número escolhido apto no grupo atual.
        List<GroupLink> linkList = links.findAllByTenantIdAndIdIn(tenantId, linkIds);
        if (linkList.size() != linkIds.size()) {
            throw notFound("Link de grupos não encontrado.");
        }
        List<String> linkProblems = new ArrayList<>();
        for (GroupLink l : linkList) {
            WhatsAppGroup current = l.getCurrentGroupId() == null ? null : groups.findById(l.getCurrentGroupId()).orElse(null);
            boolean ok = l.isEnabled() && current != null && senders.findAllByTenantIdAndGroupIdIn(tenantId,
                    List.of(current.getId())).stream().anyMatch(s -> instanceIds.contains(s.getInstanceId())
                    && canPublish(s, current));
            if (!ok) {
                linkProblems.add(l.getName());
            }
        }
        if (!draft && !linkProblems.isEmpty()) {
            throw unprocessable("group-without-sender", "Inclua o número que administra estes links (ou ative-os): "
                    + names(linkProblems));
        }

        // Texto: variáveis válidas e dentro do limite do WhatsApp para cada oferta.
        String body = r.messageBody().strip();
        Set<String> unknown = MessageRenderer.unknownVariables(body);
        if (!draft && !unknown.isEmpty()) {
            throw unprocessable("unknown-variable", "Variável desconhecida: {" + String.join("}, {", unknown) + "}.");
        }
        for (Offer o : draft ? List.<Offer>of() : offerById.values()) {
            String text = MessageRenderer.render(body, TemplateService.toData(o));
            int limit = o.getImageId() != null ? MessageRenderer.CAPTION_LIMIT : MessageRenderer.TEXT_LIMIT;
            if (text.isBlank()) {
                throw unprocessable("message-empty", "O texto fica vazio para a oferta “" + o.getTitle() + "”.");
            }
            if (text.length() > limit) {
                throw unprocessable("message-too-long", "Com a oferta “" + o.getTitle() + "”, o texto fica com "
                        + text.length() + " caracteres; o limite do WhatsApp é " + limit + ".");
            }
        }
        if (r.templateId() != null && templates.findByIdAndTenantId(r.templateId(), tenantId).isEmpty()) {
            throw notFound("Modelo não encontrado.");
        }

        // Agendamento. Já iniciada e com o mesmo início: continua no ritmo atual, sem publicar ao salvar.
        boolean continues = c.getRunCount() > 0 && c.getScheduleType() == ScheduleType.RECURRING
                && r.scheduleType() == ScheduleType.RECURRING && r.startAt() != null
                && r.startAt().toEpochMilli() == c.getStartAt().toEpochMilli();
        Instant startAt = switch (r.scheduleType()) {
            case NOW, CLONE -> now;
            case ONCE -> {
                if (draft) {
                    yield r.startAt() == null ? now : r.startAt();
                }
                if (r.startAt() == null || r.startAt().isBefore(now.minus(Duration.ofMinutes(1)))) {
                    throw unprocessable("invalid-schedule", "Escolha uma data e hora no futuro.");
                }
                yield r.startAt();
            }
            case RECURRING -> {
                if (r.repeatEveryMinutes() == null) {
                    throw unprocessable("invalid-schedule", "Escolha de quanto em quanto tempo repetir.");
                }
                if (continues) {
                    yield c.getStartAt();
                }
                if (draft && r.startAt() != null) {
                    yield r.startAt();
                }
                yield r.startAt() == null || r.startAt().isBefore(now) ? now : r.startAt();
            }
        };
        if (!draft && r.scheduleType() == ScheduleType.RECURRING && r.endAt() != null && !r.endAt().isAfter(startAt)) {
            throw unprocessable("invalid-schedule", "A data de término precisa ser depois do início.");
        }
        if ((r.windowStart() == null) != (r.windowEnd() == null)
                || (r.windowStart() != null && r.windowStart().equals(r.windowEnd()))) {
            throw unprocessable("invalid-window", "Informe o horário de início e de fim da janela de envio (diferentes).");
        }
        Instant nextRunAt = continues ? c.nextRunKeepingRhythm(now, r.repeatEveryMinutes(),
                new SendWindow(r.windowStart(), r.windowEnd(), props.zone())) : startAt;
        if (continues && r.endAt() != null && nextRunAt.isAfter(r.endAt())) {
            throw unprocessable("invalid-schedule", "A data de término precisa ser depois da próxima execução ("
                    + DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(nextRunAt.atZone(props.zone())) + ").");
        }
        long minInterval = props.minInterval().toSeconds();
        if (r.intervalSeconds() < Math.max(1, minInterval)) {
            throw unprocessable("interval-too-short",
                    "O intervalo mínimo entre mensagens de um mesmo número é de " + minInterval + " segundos.");
        }

        if (!draft) {
            senders.resetPromotion(tenantId, instanceIds);
            senders.resetJoins(instanceIds);
            senders.requestMembersCheck(tenantId);
        }
        c.configure(r.name().strip(), offerIds, groupIds, linkIds, instanceIds, r.templateId(), body, r.scheduleType(), startAt,
                r.repeatEveryMinutes(), r.endAt(), r.windowStart(), r.windowEnd(), r.intervalSeconds());
        c.configureRounds(r.offersPerRun(), Set.copyOf(r.pinnedOfferIds()), r.pinnedPerRun(), r.pinnedEveryRuns());
        c.setMixOffers(r.mixOffers());
        if (draft) {
            c.saveAsDraft();
        } else {
            c.postponeTo(nextRunAt);
        }
        if (clone) {
            c.configureClone(sources, r.offersPerRun());
        }
    }

    /** Fontes da clonagem: grupos da empresa em que um número participa e que não recebem as publicações dela. */
    private void validateSources(UUID tenantId, Set<UUID> sources, Set<UUID> targets, Set<UUID> linkIds, boolean draft) {
        List<WhatsAppGroup> found = groups.findAllByTenantIdAndIdIn(tenantId, sources);
        if (found.size() != sources.size()) {
            throw notFound("Grupo não encontrado.");
        }
        if (draft) {
            return;
        }
        if (sources.isEmpty()) {
            throw unprocessable("sources-required", "Escolha ao menos um grupo para acompanhar.");
        }
        List<String> own = found.stream().filter(g -> targets.contains(g.getId())
                || g.getLinkId() != null && linkIds.contains(g.getLinkId())).map(WhatsAppGroup::getName).toList();
        if (!own.isEmpty()) {
            throw unprocessable("source-is-target", "O mesmo grupo não pode ser acompanhado e receber: " + names(own));
        }
        Set<UUID> reachable = senders.findAllByTenantIdAndGroupIdIn(tenantId, sources).stream()
                .filter(s -> s.getStatus() == SenderStatus.ACTIVE).map(GroupSender::getGroupId).collect(Collectors.toSet());
        List<String> outside = found.stream().filter(g -> !reachable.contains(g.getId())).map(WhatsAppGroup::getName).toList();
        if (!outside.isEmpty()) {
            throw unprocessable("source-unreachable", "Nenhum número seu participa destes grupos: " + names(outside));
        }
        if (!stores.isConnected(tenantId, Marketplace.SHOPEE) && !stores.isConnected(tenantId, Marketplace.MERCADO_LIVRE)) {
            throw unprocessable("store-not-connected",
                    "Conecte a Shopee ou o Mercado Livre em Configurações → Lojas: é a sua conta que gera os seus links.");
        }
    }

    /** Já pode enviar ou será promovido a administrador pelo worker (ver AdminPromoter). */
    private boolean canPublish(GroupSender s, WhatsAppGroup g) {
        return s.canSend(g) || s.getStatus() == SenderStatus.ACTIVE && senders.hasConnectedAdmin(g.getId());
    }

    private static BusinessException offersRequired() {
        return unprocessable("offers-required", "Inclua ao menos uma oferta para publicar. Sem ofertas, salve como rascunho.");
    }

    /** Rascunho, ou ativa/pausada com próxima execução: aceita ofertas novas. */
    private static boolean hasFutureRuns(Campaign c) {
        return c.getScheduleType() != ScheduleType.CLONE && (c.getStatus() == CampaignStatus.DRAFT || c.getNextRunAt() != null
                && (c.getStatus() == CampaignStatus.ACTIVE || c.getStatus() == CampaignStatus.PAUSED));
    }

    /** Rascunho ou campanha aberta que ainda vai executar. */
    static boolean isEditable(Campaign c) {
        return c.getStatus() == CampaignStatus.DRAFT || (c.getRunCount() == 0
                || c.getNextRunAt() != null || c.getScheduleType() == ScheduleType.CLONE)
                && (c.getStatus() == CampaignStatus.ACTIVE || c.getStatus() == CampaignStatus.PAUSED);
    }

    private CampaignSummary summary(Campaign c, Stats stats, List<TargetRef> targets) {
        return new CampaignSummary(c.getId(), c.getName(), c.getStatus(), c.getPauseReason(), c.getScheduleType(),
                c.getStartAt(), c.getRepeatEveryMinutes(), c.getEndAt(), c.getWindowStart(), c.getWindowEnd(),
                c.getIntervalSeconds(), c.getNextRunAt(), c.getLastRunAt(), c.getRunCount(), c.getOfferIds().size(),
                c.getGroupIds().size(), c.getLinkIds().size(), c.getInstanceIds().size(), stats, isEditable(c),
                hasFutureRuns(c), c.getCreatedAt(), targets, c.getOffersPerRun(), c.getPinnedOfferIds().size(),
                c.getPinnedPerRun(), c.getPinnedEveryRuns(), c.isMixOffers(), c.getSourceGroupIds().size());
    }

    /** Grupos que a próxima execução alcança em cada campanha (mesma regra do planejador), por nome. */
    private Map<UUID, List<TargetRef>> targets(UUID tenantId, List<Campaign> list) {
        Set<UUID> groupIds = list.stream().flatMap(c -> c.getGroupIds().stream()).collect(Collectors.toSet());
        Set<UUID> linkIds = list.stream().flatMap(c -> c.getLinkIds().stream()).collect(Collectors.toSet());
        List<WhatsAppGroup> direct = groupIds.isEmpty() ? List.of() : groups.findAllByTenantIdAndIdIn(tenantId, groupIds);
        List<WhatsAppGroup> linked = linkIds.isEmpty() ? List.of() : groups.findPublishableInLinks(linkIds).stream()
                .filter(g -> g.getTenantId().equals(tenantId)).toList();
        Map<UUID, String> linkNames = linkIds.isEmpty() ? Map.of() : links.findAllByTenantIdAndIdIn(tenantId, linkIds)
                .stream().collect(Collectors.toMap(GroupLink::getId, GroupLink::getName));
        Map<UUID, List<TargetRef>> result = new HashMap<>();
        for (Campaign c : list) {
            Map<UUID, WhatsAppGroup> unique = new HashMap<>();
            direct.stream().filter(g -> c.getGroupIds().contains(g.getId())).forEach(g -> unique.put(g.getId(), g));
            Set<UUID> viaLink = new LinkedHashSet<>();
            linked.stream().filter(g -> c.getLinkIds().contains(g.getLinkId())).forEach(g -> {
                unique.put(g.getId(), g);
                viaLink.add(g.getId());
            });
            result.put(c.getId(), unique.values().stream()
                    .sorted(Comparator.comparing(WhatsAppGroup::getName, String.CASE_INSENSITIVE_ORDER))
                    .map(g -> new TargetRef(g.getId(), g.getName(), g.getParticipantsCount(), g.isActive(),
                            c.getGroupIds().contains(g.getId()),
                            viaLink.contains(g.getId()) && linkNames.containsKey(g.getLinkId())
                                    ? List.of(linkNames.get(g.getLinkId())) : List.of()))
                    .toList());
        }
        return result;
    }

    Map<UUID, Stats> stats(Collection<UUID> campaignIds) {
        Map<UUID, Stats> result = new HashMap<>();
        if (campaignIds.isEmpty()) {
            return result;
        }
        Map<UUID, EnumMap<PublicationStatus, Long>> counts = new HashMap<>();
        for (Object[] row : publications.countByCampaignAndStatus(campaignIds)) {
            counts.computeIfAbsent((UUID) row[0], k -> new EnumMap<>(PublicationStatus.class))
                    .put((PublicationStatus) row[1], ((Number) row[2]).longValue());
        }
        counts.forEach((id, m) -> result.put(id, new Stats(m.getOrDefault(PublicationStatus.PENDING, 0L),
                m.getOrDefault(PublicationStatus.PROCESSING, 0L), m.getOrDefault(PublicationStatus.SENT, 0L),
                m.getOrDefault(PublicationStatus.FAILED, 0L), m.getOrDefault(PublicationStatus.CANCELLED, 0L))));
        return result;
    }

    private Campaign find(UUID tenantId, UUID id) {
        return campaigns.findByIdAndTenantId(id, tenantId).orElseThrow(CampaignService::notFound);
    }

    private static String names(List<String> names) {
        List<String> shown = names.stream().limit(5).map(n -> "“" + n + "”").toList();
        return String.join(", ", shown) + (names.size() > 5 ? " e mais " + (names.size() - 5) : "") + ".";
    }

    private static BusinessException notFound() {
        return notFound("Campanha não encontrada.");
    }

    private static BusinessException notFound(String message) {
        return new BusinessException(HttpStatus.NOT_FOUND, "not-found", message);
    }

    private static BusinessException unprocessable(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }

    private static BusinessException invalidState(String message) {
        return new BusinessException(HttpStatus.CONFLICT, "invalid-campaign-state", message);
    }
}
