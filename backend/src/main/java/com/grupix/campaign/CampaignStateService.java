package com.grupix.campaign;

import com.grupix.audit.AuditService;
import com.grupix.whatsapp.InstanceRestrictedEvent;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transições automáticas de campanhas, usadas pela API e pelo worker. */
@Service
public class CampaignStateService {

    private static final Logger log = LoggerFactory.getLogger(CampaignStateService.class);

    private final CampaignRepository campaigns;
    private final PublicationRepository publications;
    private final AuditService audit;
    private final PublishingProperties props;

    public CampaignStateService(CampaignRepository campaigns, PublicationRepository publications, AuditService audit,
                                PublishingProperties props) {
        this.props = props;
        this.campaigns = campaigns;
        this.publications = publications;
        this.audit = audit;
    }

    /**
     * Chamado quando uma publicação termina. Se era a última da rodada, a espera até a próxima começa agora
     * (e a campanha é concluída se não houver próxima).
     */
    @Transactional
    public void publicationFinished(UUID campaignId) {
        campaigns.findByIdForUpdate(campaignId).ifPresent(c -> {
            boolean open = c.getStatus() == CampaignStatus.ACTIVE || c.getStatus() == CampaignStatus.PAUSED;
            // Início remarcado durante a rodada: vale o novo início.
            boolean sameSchedule = c.getLastRunAt() != null && !c.getLastRunAt().isBefore(c.getStartAt());
            if (open && sameSchedule && c.getScheduleType() == ScheduleType.RECURRING && c.getNextRunAt() != null
                    && !publications.hasOpenPublications(c.getId())) {
                Instant now = Instant.now();
                if (publications.wasRoundLostToUnavailableOffers(c.getId(), c.getRunCount())) {
                    // Nada saiu porque os produtos acabaram: a próxima da fila vai agora, sem esperar o intervalo.
                    c.postponeTo(c.window(props.zone()).nextOpening(now));
                } else {
                    c.roundFinished(now, props.zone());
                }
            }
        });
        completeIfFinished(campaignId);
    }

    /** Conclui a campanha se não houver mais execuções nem publicações em aberto. */
    @Transactional
    public void completeIfFinished(UUID campaignId) {
        campaigns.findByIdForUpdate(campaignId).ifPresent(c -> {
            if (c.getStatus() == CampaignStatus.ACTIVE && c.getScheduleType() != ScheduleType.CLONE && c.getNextRunAt() == null
                    && !publications.hasOpenPublications(c.getId())) {
                c.complete();
                audit.record(c.getTenantId(), null, "CAMPAIGN_COMPLETED", "campaign", c.getId(), null);
            }
        });
    }

    /**
     * O WhatsApp restringiu um número: pausa as campanhas que o usam. Não trocamos para outro
     * número, para não contornar a restrição. O motivo fica visível na campanha e é auditado.
     */
    @EventListener
    @Transactional
    public void onInstanceRestricted(InstanceRestrictedEvent event) {
        for (Campaign c : campaigns.findOpenByInstance(event.instanceId())) {
            if (c.getStatus() == CampaignStatus.ACTIVE) {
                pauseForRestriction(c, event.instanceName());
            }
        }
    }

    public void pauseForRestriction(Campaign c, String instanceName) {
        c.pause("O WhatsApp restringiu o número “" + instanceName + "”. A campanha foi pausada e não usamos "
                + "outro número no lugar dele.");
        audit.record(c.getTenantId(), null, "CAMPAIGN_PAUSED_RESTRICTION", "campaign", c.getId(),
                Map.of("instance", instanceName));
        log.warn("Campanha {} pausada: número restringido", c.getId());
    }
}
