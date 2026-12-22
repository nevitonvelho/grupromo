package com.grupix.campaign.worker;

import com.grupix.campaign.CampaignStateService;
import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationAttempt;
import com.grupix.campaign.PublicationAttemptRepository;
import com.grupix.campaign.PublicationRepository;
import com.grupix.campaign.PublishingProperties;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publicações que ficaram "em envio" (o worker caiu no meio do envio) não são reenviadas: o
 * WhatsApp pode já ter recebido a mensagem. Elas são encerradas como falha, com orientação para
 * conferir no grupo. Também limpa da fila mensagens de consumidores que pararam.
 */
@Component
@WorkerRole
public class PublicationReaper {

    private static final Logger log = LoggerFactory.getLogger(PublicationReaper.class);
    static final String INTERRUPTED = "O envio foi interrompido e o resultado é desconhecido. Confira no grupo; "
            + "não reenviamos para não duplicar a mensagem.";

    private final PublicationRepository publications;
    private final PublicationAttemptRepository attempts;
    private final CampaignStateService campaignState;
    private final PublicationQueue queue;
    private final PublishingProperties props;
    private final TransactionTemplate tx;

    public PublicationReaper(PublicationRepository publications, PublicationAttemptRepository attempts,
                             CampaignStateService campaignState, PublicationQueue queue, PublishingProperties props,
                             PlatformTransactionManager transactionManager) {
        this.publications = publications;
        this.attempts = attempts;
        this.campaignState = campaignState;
        this.queue = queue;
        this.props = props;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    public void scheduledTick() {
        tick(Instant.now());
        queue.dropAbandoned(props.processingTimeout());
    }

    public List<UUID> tick(Instant now) {
        List<Publication> stuck = tx.execute(s -> {
            List<Publication> list = publications.findStuckForUpdate(now.minus(props.processingTimeout()), Limit.of(100));
            for (Publication p : list) {
                p.markFailed(INTERRUPTED, true);
                attempts.save(new PublicationAttempt(p.getId(), p.getInstanceId(), PublicationAttempt.Outcome.FAILED,
                        "interrompido", now));
            }
            return list;
        });
        if (stuck == null || stuck.isEmpty()) {
            return List.of();
        }
        log.warn("{} publicações interrompidas encerradas como falha", stuck.size());
        stuck.stream().map(Publication::getCampaignId).distinct().forEach(campaignState::publicationFinished);
        return stuck.stream().map(Publication::getId).toList();
    }
}
