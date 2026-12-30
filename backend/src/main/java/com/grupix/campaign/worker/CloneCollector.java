package com.grupix.campaign.worker;

import com.grupix.campaign.Campaign;
import com.grupix.campaign.CampaignRepository;
import com.grupix.campaign.CampaignStatus;
import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationRepository;
import com.grupix.campaign.PublishingProperties;
import com.grupix.campaign.ScheduleType;
import com.grupix.group.WhatsAppGroup;
import com.grupix.shared.error.BusinessException;
import com.grupix.store.CloneProducts;
import com.grupix.store.CloneProducts.Source;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transforma os links vistos nos grupos acompanhados em publicações: descobre o produto, confere se está à venda e
 * agenda um envio por grupo de destino. Repetidos, fora do horário e acima do limite por hora são descartados.
 */
@Component
@WorkerRole
public class CloneCollector {

    private static final Logger log = LoggerFactory.getLogger(CloneCollector.class);
    private static final Duration RETRY = Duration.ofMinutes(1);
    private static final Duration GIVE_UP = Duration.ofMinutes(15);

    private final JdbcTemplate jdbc;
    private final CampaignRepository campaigns;
    private final PublicationRepository publications;
    private final RoundSelector rounds;
    private final CloneProducts products;
    private final PublishingProperties props;
    private final TransactionTemplate tx;

    public CloneCollector(JdbcTemplate jdbc, CampaignRepository campaigns, PublicationRepository publications,
                          RoundSelector rounds, CloneProducts products, PublishingProperties props,
                          PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.campaigns = campaigns;
        this.publications = publications;
        this.rounds = rounds;
        this.products = products;
        this.props = props;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private record Link(UUID id, UUID campaignId, UUID tenantId, String url) {
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT15S")
    public void scheduledTick() {
        tick(Instant.now());
    }

    public void tick(Instant now) {
        jdbc.update("DELETE FROM clone_links WHERE created_at < ?", now.minus(GIVE_UP).atOffset(ZoneOffset.UTC));
        // Adia antes de consultar a loja: se algo falhar, o link é tentado de novo; se der certo, é apagado.
        List<Link> links = jdbc.query("""
                UPDATE clone_links l SET next_at = ? FROM campaigns c
                 WHERE c.id = l.campaign_id AND l.id IN (SELECT id FROM clone_links WHERE next_at <= ?
                       ORDER BY created_at LIMIT 5 FOR UPDATE SKIP LOCKED)
                RETURNING l.id, l.campaign_id, c.tenant_id, l.link""",
                (rs, i) -> new Link(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4)),
                now.plus(RETRY).atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC));
        for (Link link : links) {
            try {
                collect(link, now);
                jdbc.update("DELETE FROM clone_links WHERE id = ?", link.id());
            } catch (BusinessException ex) {
                log.warn("Clonagem {}: loja não respondeu ({})", link.campaignId(), ex.getCode());
            } catch (RuntimeException ex) {
                log.error("Clonagem {}: falha ao analisar um link", link.campaignId(), ex);
            }
        }
    }

    private void collect(Link link, Instant now) {
        Source product = products.source(link.tenantId(), link.url()).orElse(null);
        if (product == null || !Boolean.TRUE.equals(tx.execute(s -> campaigns.findById(link.campaignId())
                .filter(c -> !destinations(c, product.key(), now).isEmpty()).isPresent()))) {
            return;
        }
        Optional<String> title = products.title(link.tenantId(), product);
        if (title.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(s -> campaigns.findByIdForUpdate(link.campaignId()).ifPresent(c -> {
            List<WhatsAppGroup> targets = destinations(c, product.key(), now);
            if (targets.isEmpty()) {
                return;
            }
            List<Publication> created = new ArrayList<>();
            for (WhatsAppGroup g : targets) {
                created.add(Publication.ofProduct(c, c.getRunCount() + 1, created.size(), product.key(), product.url(), title.get(),
                        g.getId(), g.getName(), now));
            }
            publications.saveAll(created);
            c.registerRun(now, props.zone());
            log.info("Clonagem {}: produto novo para {} grupo(s)", c.getId(), created.size());
        }));
    }

    /** Grupos que ainda não receberam o produto; vazio também fora do horário ou acima do limite por hora. */
    private List<WhatsAppGroup> destinations(Campaign c, String key, Instant now) {
        if (c.getStatus() != CampaignStatus.ACTIVE || c.getScheduleType() != ScheduleType.CLONE
                || !c.window(props.zone()).isOpen(now)
                || publications.countRunsSince(c.getId(), now.minus(Duration.ofHours(1))) >= c.getOffersPerRun()) {
            return List.of();
        }
        return rounds.targets(c).stream().filter(WhatsAppGroup::isActive)
                .filter(g -> !publications.hasProductSince(g.getId(), key, now.minus(props.repeatGuard()))).toList();
    }
}
