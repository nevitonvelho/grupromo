package com.grupix.campaign.worker;

import com.grupix.campaign.Campaign;
import com.grupix.campaign.CampaignStatus;
import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationRepository;
import com.grupix.campaign.PublishingProperties;
import com.grupix.campaign.ScheduleType;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Escolhe o que sai em cada rodada e em que ordem. Usado para planejar e para mostrar a próxima rodada na tela. */
@Component
public class RoundSelector {

    /** Uma oferta em um grupo. */
    record Item(Offer offer, WhatsAppGroup group) {
    }

    private final PublicationRepository publications;
    private final WhatsAppGroupRepository groups;
    private final PublishingProperties props;

    public RoundSelector(PublicationRepository publications, WhatsAppGroupRepository groups, PublishingProperties props) {
        this.publications = publications;
        this.groups = groups;
        this.props = props;
    }

    /** Ofertas da rodada em andamento que ainda vão sair ou, sem rodada aberta, as da próxima; na ordem de envio. */
    public List<UUID> upcoming(Campaign c, Map<UUID, Offer> offerById, Instant now) {
        if (c.getStatus() == CampaignStatus.COMPLETED || c.getStatus() == CampaignStatus.CANCELLED) {
            return List.of();
        }
        List<UUID> open = publications.findOpenInOrder(c.getId()).stream().map(Publication::getOfferId)
                .filter(Objects::nonNull).distinct().toList();
        if (!open.isEmpty()) {
            return open;
        }
        if (c.getScheduleType() != ScheduleType.RECURRING) {
            return c.getRunCount() > 0 ? List.of() : all(c, offerById).stream()
                    .filter(o -> o.getStatus() == OfferStatus.ACTIVE).map(Offer::getId).toList();
        }
        Instant at = c.getNextRunAt() != null && c.getNextRunAt().isAfter(now) ? c.getNextRunAt() : now;
        return next(c, c.getRunCount() + 1, offerById, targets(c), at).stream().map(i -> i.offer().getId()).distinct().toList();
    }

    /** Campanha única: todas as ofertas, na ordem de envio. */
    static List<Offer> all(Campaign c, Map<UUID, Offer> offerById) {
        List<Offer> list = c.getOfferIds().stream().map(offerById::get).filter(Objects::nonNull).toList();
        return c.isMixOffers() ? OfferMixer.pick(list, List.of(), list.size()) : list;
    }

    List<WhatsAppGroup> targets(Campaign c) {
        Map<UUID, WhatsAppGroup> unique = new LinkedHashMap<>();
        groups.findAllById(c.getGroupIds()).forEach(g -> unique.put(g.getId(), g));
        if (!c.getLinkIds().isEmpty()) {
            // Sequências: todos os grupos que já foram destino do link, inclusive os criados depois da campanha.
            groups.findPublishableInLinks(c.getLinkIds()).stream()
                    .filter(g -> g.getTenantId().equals(c.getTenantId()))
                    .forEach(g -> unique.putIfAbsent(g.getId(), g));
        }
        return unique.values().stream()
                .sorted(Comparator.comparing(WhatsAppGroup::getName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /**
     * Rodada de até N ofertas: a cota de fixadas (em rodízio) e o resto da fila. Na fila vêm primeiro as que nunca
     * saíram nesta campanha e depois as publicadas há mais tempo. O que saiu há pouco no grupo não entra.
     */
    List<Item> next(Campaign c, int run, Map<UUID, Offer> offerById, List<WhatsAppGroup> targets, Instant now) {
        List<WhatsAppGroup> open = targets.stream().filter(WhatsAppGroup::isActive).toList();
        if (open.isEmpty()) {
            return List.of();
        }
        Set<List<Object>> recent = publications.findSentSince(open.stream().map(WhatsAppGroup::getId).toList(),
                now.minus(props.repeatGuard())).stream().map(r -> List.of(r[0], r[1])).collect(Collectors.toSet());
        List<Object[]> planned = publications.findLastPlannedByOffer(c.getId());
        Map<UUID, Instant> lastPlanned = planned.stream().collect(Collectors.toMap(r -> (UUID) r[0], r -> (Instant) r[1]));
        List<Offer> active = c.getOfferIds().stream().map(offerById::get)
                .filter(o -> o != null && o.getStatus() == OfferStatus.ACTIVE).toList();
        Predicate<Offer> pinned = o -> c.getPinnedOfferIds().contains(o.getId());
        List<Offer> queue = active.stream().filter(pinned.negate())
                .filter(o -> open.stream().anyMatch(g -> !recent.contains(List.<Object>of(g.getId(), o.getId()))))
                .sorted(Comparator.comparing((Offer o) -> lastPlanned.getOrDefault(o.getId(), Instant.MIN))).toList();
        int size = c.getOffersPerRun() == null ? active.size() : c.getOffersPerRun();
        List<Offer> round = new ArrayList<>();
        if (pinnedDue(c, run, planned, queue.isEmpty(), size, now)) {
            // As fixadas nunca ocupam a rodada inteira enquanto houver ofertas na fila.
            int quota = queue.isEmpty() || size == 1 ? c.getPinnedPerRun() : Math.min(c.getPinnedPerRun(), size - 1);
            active.stream().filter(pinned)
                    .sorted(Comparator.comparing((Offer o) -> lastPlanned.getOrDefault(o.getId(), Instant.MIN)))
                    .limit(Math.min(quota, size)).forEach(round::add);
        }
        int limit = size - round.size();
        if (c.isMixOffers()) {
            List<Offer> previous = lastSent(c, offerById);
            // Primeiro as que nunca saíram; para completar, só entre as publicadas há mais tempo (ninguém fica esquecido).
            List<Offer> chosen = new ArrayList<>(OfferMixer.pick(
                    queue.stream().filter(o -> !lastPlanned.containsKey(o.getId())).toList(), previous, limit));
            if (chosen.size() < limit) {
                List<Offer> oldest = queue.stream().filter(o -> lastPlanned.containsKey(o.getId())).limit(3L * limit).toList();
                chosen.addAll(OfferMixer.pick(oldest, Stream.concat(previous.stream(), chosen.stream()).toList(),
                        limit - chosen.size()));
            }
            round.addAll(chosen);
            round = OfferMixer.pick(round, previous, round.size());
        } else {
            round.addAll(queue.stream().limit(limit).toList());
        }
        List<Item> items = new ArrayList<>();
        for (Offer o : round) {
            for (WhatsAppGroup g : open) {
                if (pinned.test(o) || !recent.contains(List.<Object>of(g.getId(), o.getId()))) {
                    items.add(new Item(o, g));
                }
            }
        }
        return items;
    }

    /** Se é a vez das fixadas, contando as rodadas desde a última em que uma delas saiu. */
    private static boolean pinnedDue(Campaign c, int run, List<Object[]> planned, boolean queueEmpty, int size, Instant now) {
        List<Object[]> last = planned.stream().filter(r -> c.getPinnedOfferIds().contains((UUID) r[0])).toList();
        if (last.isEmpty()) {
            return true;
        }
        // Com uma única oferta por rodada, fixadas e fila se alternam.
        int every = size == 1 && !queueEmpty ? Math.max(2, c.getPinnedEveryRuns()) : c.getPinnedEveryRuns();
        int lastRun = last.stream().mapToInt(r -> ((Number) r[2]).intValue()).max().orElse(0);
        if (run - lastRun >= every) {
            return true;
        }
        // Sem fila não há rodadas para contar: vale o tempo que elas levariam.
        Instant lastAt = last.stream().map(r -> (Instant) r[1]).max(Comparator.naturalOrder()).orElseThrow();
        return queueEmpty && !now.isBefore(lastAt.plus(Duration.ofMinutes((long) every * c.getRepeatEveryMinutes())));
    }

    /** Últimas ofertas enviadas pela campanha, da mais antiga à mais nova, para a rodada não começar repetindo o assunto. */
    private List<Offer> lastSent(Campaign c, Map<UUID, Offer> offerById) {
        return publications.findLastSentByOffer(c.getId()).stream()
                .sorted(Comparator.comparing((Object[] r) -> (Instant) r[1]).reversed())
                .map(r -> offerById.get((UUID) r[0])).filter(Objects::nonNull).limit(OfferMixer.MEMORY).toList().reversed();
    }
}
