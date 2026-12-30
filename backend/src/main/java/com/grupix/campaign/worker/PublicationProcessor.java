package com.grupix.campaign.worker;

import com.grupix.campaign.Campaign;
import com.grupix.campaign.CampaignRepository;
import com.grupix.campaign.CampaignStateService;
import com.grupix.campaign.CampaignStatus;
import com.grupix.campaign.Publication;
import com.grupix.campaign.PublicationAttempt;
import com.grupix.campaign.PublicationAttempt.Outcome;
import com.grupix.campaign.PublicationAttemptRepository;
import com.grupix.campaign.PublicationRepository;
import com.grupix.campaign.PublishingProperties;
import com.grupix.campaign.SendWindow;
import com.grupix.campaign.worker.SendThrottle.Acquired;
import com.grupix.campaign.worker.SendThrottle.Wait;
import com.grupix.group.GroupSender;
import com.grupix.group.GroupSenderRepository;
import com.grupix.group.SenderStatus;
import com.grupix.group.WhatsAppGroup;
import com.grupix.group.WhatsAppGroupRepository;
import com.grupix.integration.evolution.EvolutionApiClient;
import com.grupix.integration.evolution.EvolutionException;
import com.grupix.media.ImageFormat;
import com.grupix.media.ImageProcessor;
import com.grupix.media.ImageProcessor.ProcessedImage;
import com.grupix.media.MediaService;
import com.grupix.media.MediaService.StoredMedia;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferRepository;
import com.grupix.offer.OfferService;
import com.grupix.offer.OfferStatus;
import com.grupix.shared.error.BusinessException;
import com.grupix.store.CloneProducts;
import com.grupix.store.CloneProducts.CloneProduct;
import com.grupix.store.OfferStoreChecker;
import com.grupix.template.MessageRenderer;
import com.grupix.template.TemplateService;
import com.grupix.tenant.Tenant;
import com.grupix.tenant.TenantRepository;
import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import com.grupix.whatsapp.WhatsAppInstanceRepository;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envia uma publicação. Etapas:
 * <ol>
 *   <li>reivindica a publicação (PENDING → PROCESSING, compare-and-set no banco);</li>
 *   <li>confere o preço e a disponibilidade na API da loja, se a empresa a conectou;</li>
 *   <li>confere oferta, grupo, janela de horário, repetição recente e números restringidos;</li>
 *   <li>escolhe o número: entre os conectados e autorizados no grupo, o que menos enviou hoje e está
 *       livre agora; após falha técnica, prefere outro (nunca por causa de restrição);</li>
 *   <li>respeita os limites de cada número (intervalo, por hora, por dia);</li>
 *   <li>envia pela Evolution fora de transação e registra o resultado.</li>
 * </ol>
 * Falhas temporárias são tentadas de novo com espera crescente (1 min, 4 min, 16 min...);
 * recusas do WhatsApp (4xx) falham de imediato.
 */
@Component
@WorkerRole
public class PublicationProcessor {

    private static final Logger log = LoggerFactory.getLogger(PublicationProcessor.class);

    private static final Duration PROMOTION_WAIT = Duration.ofSeconds(30);
    /** Oferta clonada parada na fila (limites dos números) além disto perdeu o momento. */
    private static final Duration CLONE_TTL = Duration.ofHours(3);

    private final PublicationRepository publications;
    private final PublicationAttemptRepository attempts;
    private final CampaignRepository campaigns;
    private final CampaignStateService campaignState;
    private final OfferRepository offers;
    private final WhatsAppGroupRepository groups;
    private final GroupSenderRepository senders;
    private final WhatsAppInstanceRepository instances;
    private final MediaService media;
    private final ImageProcessor images;
    private final TenantRepository tenants;
    private final EvolutionApiClient evolution;
    private final OfferStoreChecker storeChecker;
    private final CloneProducts cloneProducts;
    private final SendThrottle throttle;
    private final PublishingProperties props;
    private final TransactionTemplate tx;

    public PublicationProcessor(PublicationRepository publications, PublicationAttemptRepository attempts,
                                CampaignRepository campaigns, CampaignStateService campaignState, OfferRepository offers,
                                WhatsAppGroupRepository groups, GroupSenderRepository senders,
                                WhatsAppInstanceRepository instances, MediaService media, ImageProcessor images,
                                TenantRepository tenants, EvolutionApiClient evolution, OfferStoreChecker storeChecker,
                                CloneProducts cloneProducts,
                                SendThrottle throttle, PublishingProperties props,
                                PlatformTransactionManager transactionManager) {
        this.publications = publications;
        this.attempts = attempts;
        this.campaigns = campaigns;
        this.campaignState = campaignState;
        this.offers = offers;
        this.groups = groups;
        this.senders = senders;
        this.instances = instances;
        this.media = media;
        this.images = images;
        this.tenants = tenants;
        this.evolution = evolution;
        this.storeChecker = storeChecker;
        this.cloneProducts = cloneProducts;
        this.throttle = throttle;
        this.props = props;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Dados para o envio, montados dentro da transação e usados fora dela. */
    record SendJob(UUID publicationId, UUID campaignId, UUID instanceId, String instanceName, String evolutionName,
                   String groupJid, String text, byte[] image, String mimeType, ImageFormat imageFormat, String lockToken,
                   int intervalSeconds) {
    }

    public void process(UUID publicationId) {
        Instant now = Instant.now();
        Integer claimed = tx.execute(s -> publications.claim(publicationId, now));
        if (claimed == null || claimed == 0) {
            return; // já processada, cancelada, adiada ou campanha pausada
        }
        SendJob job;
        try {
            // Fora de transação: a loja pode demorar a responder.
            StoreCheck check = checkStore(publicationId, now);
            job = tx.execute(s -> {
                if (check.hold() != null) {
                    retryOrFail(publications.findById(publicationId).orElseThrow(), null, check.hold(), now);
                    return null;
                }
                return prepare(publicationId, now, check.product());
            });
        } catch (RuntimeException ex) {
            log.error("Falha ao preparar a publicação {}", publicationId, ex);
            tx.executeWithoutResult(s -> publications.findById(publicationId).ifPresent(p -> {
                p.markFailed("Erro interno ao preparar o envio.", false);
                attempts.save(new PublicationAttempt(p.getId(), null, Outcome.FAILED, "Erro interno", now));
            }));
            finish(publicationId);
            return;
        }
        if (job == null) {
            finish(publicationId);
            return;
        }
        String messageId = null;
        EvolutionException failure = null;
        try {
            if (job.image() != null) {
                ProcessedImage image = formatImage(job);
                messageId = evolution.sendImage(job.evolutionName(), job.groupJid(), image.bytes(), image.contentType(),
                        "oferta." + image.extension(), job.text());
            } else {
                messageId = evolution.sendText(job.evolutionName(), job.groupJid(), job.text());
            }
        } catch (EvolutionException ex) {
            failure = ex;
        } catch (RuntimeException ex) {
            log.error("Erro inesperado ao enviar a publicação {}", publicationId, ex);
            failure = new EvolutionException(0, "erro inesperado");
        }
        Instant done = Instant.now();
        String sentId = messageId;
        EvolutionException error = failure;
        tx.executeWithoutResult(s -> complete(job, sentId, error, done));
        finish(publicationId);
    }

    /** {@code hold}: motivo para esperar. {@code product}: produto clonado, só em memória (nulo se acabou). */
    private record StoreCheck(String hold, CloneProduct product) {
    }

    /** Preço e disponibilidade do momento (a oferta do cadastro já fica atualizada ou desativada). */
    private StoreCheck checkStore(UUID publicationId, Instant now) {
        Publication p = publications.findById(publicationId).orElseThrow();
        boolean clone = p.getProductKey() != null;
        if ((p.getOfferId() == null && !clone) || !campaigns.findById(p.getCampaignId()).orElseThrow().window(props.zone()).isOpen(now)) {
            return new StoreCheck(null, null);
        }
        if (!clone) {
            return new StoreCheck(offers.findById(p.getOfferId()).flatMap(storeChecker::beforeSending).orElse(null), null);
        }
        if (isStale(p, now)) {
            return new StoreCheck(null, null);
        }
        try {
            return new StoreCheck(null, cloneProducts.load(p.getTenantId(), p.getProductKey(), p.getProductUrl()).orElse(null));
        } catch (BusinessException ex) {
            return new StoreCheck("Não foi possível buscar o produto na loja. " + ex.getMessage(), null);
        }
    }

    /** Aplica o formato escolhido pela empresa; se não der, envia a imagem original. */
    private ProcessedImage formatImage(SendJob job) {
        try {
            return images.format(job.image(), job.mimeType(), job.imageFormat());
        } catch (IOException | RuntimeException ex) {
            log.warn("Publicação {}: imagem enviada sem ajuste de formato", job.publicationId(), ex);
            return new ProcessedImage(job.image(), job.mimeType(), job.mimeType().endsWith("png") ? "png" : "jpg", 0, 0);
        }
    }

    private static boolean isStale(Publication p, Instant now) {
        return p.getProductKey() != null && p.getCreatedAt().isBefore(now.minus(CLONE_TTL));
    }

    private SendJob prepare(UUID publicationId, Instant now, CloneProduct product) {
        Publication p = publications.findById(publicationId).orElseThrow();
        Campaign c = campaigns.findById(p.getCampaignId()).orElseThrow();
        boolean clone = p.getProductKey() != null;
        if (isStale(p, now)) {
            return cancel(p, "Esperou mais de " + CLONE_TTL.toHours() + " h na fila; a oferta clonada pode ter mudado.");
        }
        SendWindow window = c.window(props.zone());
        if (!window.isOpen(now)) {
            p.postpone(window.nextOpening(now));
            return null;
        }
        Offer offer = clone ? product == null ? null : product.offer()
                : p.getOfferId() == null ? null : offers.findById(p.getOfferId()).orElse(null);
        if (offer == null && clone) {
            return cancel(p, "O produto não está mais à venda na loja.");
        }
        if (offer == null) {
            return cancel(p, "A oferta foi excluída.");
        }
        if (offer.getStatus() != OfferStatus.ACTIVE) {
            return cancel(p, offer.getUnavailableReason() == null ? "A oferta foi desativada."
                    : offer.getUnavailableReason() + " Não enviamos e seguimos para a próxima da fila.");
        }
        if (offer.isExpired(now)) {
            return cancel(p, OfferService.EXPIRED + " Não enviamos e seguimos para a próxima da fila.");
        }
        WhatsAppGroup group = p.getGroupId() == null ? null : groups.findById(p.getGroupId()).orElse(null);
        if (group == null) {
            return cancel(p, "O grupo foi excluído.");
        }
        if (!group.isActive()) {
            return cancel(p, "O grupo foi desativado para publicações.");
        }
        // Fixadas repetem em toda rodada por escolha do cliente.
        if (!clone && !c.getPinnedOfferIds().contains(offer.getId())
                && publications.wasSentSince(group.getId(), offer.getId(), now.minus(props.repeatGuard()))) {
            return cancel(p, "Esta oferta já foi publicada neste grupo nas últimas " + props.repeatGuard().toHours()
                    + " h. Não repetimos para evitar spam.");
        }

        Map<UUID, WhatsAppInstance> allowed = instances.findAllById(c.getInstanceIds()).stream()
                .collect(Collectors.toMap(WhatsAppInstance::getId, Function.identity()));
        WhatsAppInstance restricted = allowed.values().stream()
                .filter(i -> i.getStatus() == InstanceStatus.RESTRICTED).findFirst().orElse(null);
        if (restricted != null) {
            if (c.getStatus() == CampaignStatus.ACTIVE) {
                campaignState.pauseForRestriction(campaigns.findByIdForUpdate(c.getId()).orElseThrow(),
                        restricted.getDisplayName());
            }
            p.postpone(now);
            return null;
        }

        List<GroupSender> inGroup = senders.findAllByTenantIdAndGroupIdIn(p.getTenantId(), List.of(group.getId()))
                .stream().filter(s -> allowed.containsKey(s.getInstanceId())).toList();
        List<GroupSender> eligible = inGroup.stream()
                .filter(s -> s.getStatus() == SenderStatus.ACTIVE && s.canSend(group))
                .sorted(Comparator.comparingInt(GroupSender::getPriority))
                .toList();
        if (eligible.isEmpty() && inGroup.stream().anyMatch(s -> s.awaitsPromotion()
                && allowed.get(s.getInstanceId()).getStatus() == InstanceStatus.CONNECTED)
                && senders.hasConnectedAdmin(group.getId())) {
            p.postpone(window.nextOpening(now.plus(PROMOTION_WAIT))); // o AdminPromoter está promovendo o número
            return null;
        }
        if (eligible.isEmpty()) {
            p.markFailed("Nenhum dos números da campanha pode publicar neste grupo (saiu do grupo ou não é "
                    + "administrador em grupo só de admins).", true);
            attempts.save(new PublicationAttempt(p.getId(), null, Outcome.FAILED, "sem número autorizado", now));
            return null;
        }
        List<WhatsAppInstance> connected = eligible.stream().map(s -> allowed.get(s.getInstanceId()))
                .filter(i -> i.getStatus() == InstanceStatus.CONNECTED).toList();
        if (connected.isEmpty()) {
            retryOrFail(p, null, "Nenhum número conectado para publicar neste grupo.", now);
            return null;
        }
        // Falha técnica com um número → tenta um alternativo conectado e autorizado no grupo.
        Set<UUID> failedBefore = attempts.findAllByPublicationIdOrderByAtAsc(p.getId()).stream()
                .filter(a -> a.getOutcome() == Outcome.RETRY && a.getInstanceId() != null)
                .map(PublicationAttempt::getInstanceId).collect(Collectors.toSet());
        List<WhatsAppInstance> fresh = connected.stream().filter(i -> !failedBefore.contains(i.getId())).toList();
        List<WhatsAppInstance> candidates = fresh.isEmpty() ? connected : fresh;

        String text = TemplateService.text(c.getMessageBody(), offer);
        StoredMedia image = null;
        if (offer.getImageId() != null) {
            try {
                image = media.load(p.getTenantId(), offer.getImageId());
            } catch (RuntimeException ex) {
                log.warn("Imagem da oferta {} indisponível; publicando só o texto", offer.getId());
            }
        }
        ProcessedImage photo = clone ? product.image() : image == null ? null
                : new ProcessedImage(image.content(), image.file().getContentType(), null, 0, 0);
        int limit = photo != null ? MessageRenderer.CAPTION_LIMIT : MessageRenderer.TEXT_LIMIT;
        if (text.isBlank()) {
            p.markFailed("O texto da mensagem ficou vazio.", true);
            return null;
        }
        if (text.length() > limit) {
            p.markFailed("O texto tem " + text.length() + " caracteres; o limite do WhatsApp é " + limit + ".", true);
            return null;
        }

        // Divide a carga: o que menos enviou hoje primeiro; empate fica com a prioridade no grupo (ordem estável).
        Map<UUID, Long> sentToday = candidates.stream()
                .collect(Collectors.toMap(WhatsAppInstance::getId, i -> throttle.sentToday(i.getId(), now)));
        WhatsAppInstance chosen = null;
        String token = null;
        Instant earliest = null;
        for (WhatsAppInstance i : candidates.stream()
                .sorted(Comparator.comparingLong(x -> sentToday.get(x.getId()))).toList()) {
            SendThrottle.Decision decision = throttle.acquire(i.getId(), now);
            if (decision instanceof Acquired acquired) {
                chosen = i;
                token = acquired.token();
                break;
            }
            Instant until = ((Wait) decision).until();
            earliest = earliest == null || until.isBefore(earliest) ? until : earliest;
        }
        if (chosen == null) {
            p.postpone(window.nextOpening(earliest));
            return null;
        }
        return new SendJob(p.getId(), c.getId(), chosen.getId(), chosen.getDisplayName(), chosen.getEvolutionName(),
                group.getJid(), text, photo == null ? null : photo.bytes(),
                photo == null ? null : photo.contentType(),
                photo == null ? null : tenants.findById(p.getTenantId()).map(Tenant::getImageFormat).orElse(ImageFormat.ORIGINAL),
                token, c.getIntervalSeconds());
    }

    private void complete(SendJob job, String messageId, EvolutionException error, Instant now) {
        Publication p = publications.findById(job.publicationId()).orElseThrow();
        if (error == null) {
            p.markSent(job.instanceId(), job.instanceName(), messageId, now);
            attempts.save(new PublicationAttempt(p.getId(), job.instanceId(), Outcome.SENT, null, now));
            throttle.recordSent(job.instanceId(), job.lockToken(), now, job.intervalSeconds());
            log.info("Publicação {} enviada pelo número {}", p.getId(), job.instanceId());
            return;
        }
        throttle.recordFailure(job.instanceId(), job.lockToken(), now);
        p.usedInstance(job.instanceId(), job.instanceName());
        if (isRejection(error)) {
            String msg = "O WhatsApp recusou a mensagem (HTTP " + error.getStatus() + "). O número pode não "
                    + "participar mais do grupo ou não ter permissão para enviar nele.";
            p.markFailed(msg, true);
            attempts.save(new PublicationAttempt(p.getId(), job.instanceId(), Outcome.FAILED, msg, now));
            return;
        }
        retryOrFail(p, job.instanceId(), error.getStatus() == 0
                ? "O serviço de WhatsApp não respondeu."
                : "O serviço de WhatsApp falhou (HTTP " + error.getStatus() + ").", now);
    }

    private void retryOrFail(Publication p, UUID instanceId, String error, Instant now) {
        if (p.getAttempts() + 1 >= props.maxAttempts()) {
            p.markFailed(error + " Tentativas esgotadas.", true);
            attempts.save(new PublicationAttempt(p.getId(), instanceId, Outcome.FAILED, error, now));
            return;
        }
        Duration wait = props.retryBase().multipliedBy((long) Math.pow(4, p.getAttempts()));
        p.retryAt(now.plus(wait), error + " Nova tentativa em " + wait.toMinutes() + " min.");
        attempts.save(new PublicationAttempt(p.getId(), instanceId, Outcome.RETRY, error, now));
    }

    /** 4xx do WhatsApp/Evolution = recusa definitiva (exceto 404 da instância, 408 e 429, que são temporários). */
    static boolean isRejection(EvolutionException ex) {
        int s = ex.getStatus();
        return s >= 400 && s < 500 && s != 404 && s != 408 && s != 429 && s != 401;
    }

    private SendJob cancel(Publication p, String reason) {
        p.cancel(reason);
        return null;
    }

    private void finish(UUID publicationId) {
        publications.findById(publicationId).ifPresent(p -> {
            if (p.getStatus().isFinal()) {
                campaignState.publicationFinished(p.getCampaignId());
            }
        });
    }
}
