package com.grupix.campaign.worker;

import com.grupix.audit.AuditService;
import com.grupix.campaign.Campaign;
import com.grupix.campaign.CampaignRepository;
import com.grupix.campaign.CampaignStateService;
import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationRepository;
import com.grupix.campaign.PublishingProperties;
import com.grupix.campaign.ScheduleType;
import com.grupix.campaign.SendWindow;
import com.grupix.group.WhatsAppGroup;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferRepository;
import com.grupix.offer.OfferStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gera as publicações de cada execução vencida das campanhas. As únicas publicam todas as ofertas; as
 * recorrentes publicam em rodadas (ver {@link RoundSelector}). Uma rodada só começa depois que a anterior termina.
 */
@Component
@WorkerRole
public class CampaignPlanner {

    private static final Logger log = LoggerFactory.getLogger(CampaignPlanner.class);
    private static final Duration BUSY_RETRY = Duration.ofMinutes(1);

    private final CampaignRepository campaigns;
    private final PublicationRepository publications;
    private final OfferRepository offers;
    private final RoundSelector rounds;
    private final CampaignStateService state;
    private final AuditService audit;
    private final PublishingProperties props;
    private final TransactionTemplate tx;

    public CampaignPlanner(CampaignRepository campaigns, PublicationRepository publications, OfferRepository offers,
                           RoundSelector rounds, CampaignStateService state, AuditService audit, PublishingProperties props,
                           PlatformTransactionManager transactionManager) {
        this.tx = new TransactionTemplate(transactionManager);
        this.campaigns = campaigns;
        this.publications = publications;
        this.offers = offers;
        this.rounds = rounds;
        this.state = state;
        this.audit = audit;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT10S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    /** Transação explícita: o agendador chama este método de dentro da própria classe (sem proxy). */
    public int tick(Instant now) {
        Integer count = tx.execute(s -> {
            List<Campaign> due = campaigns.findDueForUpdate(now, Limit.of(20));
            for (Campaign c : due) {
                run(c, now);
            }
            return due.size();
        });
        return count == null ? 0 : count;
    }

    private void run(Campaign c, Instant now) {
        SendWindow window = c.window(props.zone());
        Instant runAt = window.nextOpening(now);
        if (c.endsBefore(runAt)) {
            // Execução atrasada (ex.: servidor parado) ou adiada pela janela para depois do término.
            c.endSchedule();
            state.completeIfFinished(c.getId());
            log.info("Campanha {}: término atingido, sem novas execuções", c.getId());
            return;
        }
        if (!window.isOpen(now)) {
            c.postponeTo(runAt);
            return;
        }
        if (c.getRunCount() > 0 && publications.hasOpenPublications(c.getId())) {
            // A rodada em andamento define a próxima ao terminar; aqui só aguardamos.
            c.postponeTo(now.plus(BUSY_RETRY));
            return;
        }
        Map<UUID, Offer> offerById = offers.findAllById(c.getOfferIds()).stream()
                .collect(Collectors.toMap(Offer::getId, Function.identity()));
        if (offerById.isEmpty()) {
            c.pause("Todas as ofertas desta campanha foram excluídas. Inclua ofertas e retome para publicar.");
            audit.record(c.getTenantId(), null, "CAMPAIGN_PAUSED_NO_OFFERS", "campaign", c.getId(), null);
            return;
        }
        List<WhatsAppGroup> targets = rounds.targets(c);
        int run = c.getRunCount() + 1;
        List<Publication> created = c.getScheduleType() == ScheduleType.RECURRING
                ? planRound(c, run, rounds.next(c, run, offerById, targets, now), now) : planAll(c, run, offerById, targets, now);
        if (created.isEmpty() && c.getScheduleType() == ScheduleType.RECURRING) {
            // Fila em dia: nada a publicar até entrar oferta nova ou vencer o prazo para repetir.
            c.advance(now, props.zone());
            state.completeIfFinished(c.getId());
            log.info("Campanha {}: nenhuma oferta a publicar nesta rodada", c.getId());
            return;
        }
        publications.saveAll(created);
        c.registerRun(now, props.zone());
        if (c.getNextRunAt() == null && created.stream().allMatch(p -> p.getStatus().isFinal())) {
            c.complete();
        }
        log.info("Campanha {}: execução {} com {} publicações", c.getId(), run, created.size());
    }

    /** Campanha única: todas as ofertas em todos os grupos. */
    private static List<Publication> planAll(Campaign c, int run, Map<UUID, Offer> offerById, List<WhatsAppGroup> targets,
                                             Instant now) {
        List<Publication> created = new ArrayList<>();
        for (Offer offer : RoundSelector.all(c, offerById)) {
            for (WhatsAppGroup group : targets) {
                Publication p = publication(c, run, created.size(), offer, group, now);
                if (offer.getStatus() != OfferStatus.ACTIVE) {
                    p.cancel("A oferta está desativada.");
                } else if (!group.isActive()) {
                    p.cancel("O grupo está desativado para publicações.");
                }
                created.add(p);
            }
        }
        return created;
    }

    private static List<Publication> planRound(Campaign c, int run, List<RoundSelector.Item> items, Instant now) {
        List<Publication> created = new ArrayList<>();
        items.forEach(i -> created.add(publication(c, run, created.size(), i.offer(), i.group(), now)));
        return created;
    }

    private static Publication publication(Campaign c, int run, int seq, Offer offer, WhatsAppGroup group, Instant now) {
        return new Publication(c, run, seq, offer.getId(), offer.getTitle(), group.getId(), group.getName(), now);
    }
}
