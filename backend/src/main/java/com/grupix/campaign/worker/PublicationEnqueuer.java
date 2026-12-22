package com.grupix.campaign.worker;

import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Move as publicações vencidas para a fila do Redis. Marca {@code queued_at} no banco antes; se a
 * mensagem se perder, a publicação volta para a fila depois de {@link #LOST_AFTER}.
 */
@Component
@WorkerRole
public class PublicationEnqueuer {

    static final Duration LOST_AFTER = Duration.ofMinutes(5);

    private final PublicationRepository publications;
    private final PublicationQueue queue;
    private final TransactionTemplate tx;

    public PublicationEnqueuer(PublicationRepository publications, PublicationQueue queue,
                               PlatformTransactionManager transactionManager) {
        this.publications = publications;
        this.queue = queue;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "PT3S", initialDelayString = "PT15S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    public List<UUID> tick(Instant now) {
        List<UUID> ids = tx.execute(s -> {
            List<Publication> ready = publications.findReadyForUpdate(now, now.minus(LOST_AFTER), Limit.of(200));
            ready.forEach(p -> p.markQueued(now));
            return ready.stream().map(Publication::getId).toList();
        });
        if (ids != null && !ids.isEmpty()) {
            queue.add(ids);
        }
        return ids == null ? List.of() : ids;
    }
}
