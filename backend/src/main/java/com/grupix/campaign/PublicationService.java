package com.grupix.campaign;

import com.grupix.campaign.dto.CampaignDtos.PublicationPage;
import com.grupix.campaign.dto.CampaignDtos.PublicationResponse;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferRepository;
import com.grupix.shared.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Histórico de publicações da empresa (todas as campanhas). */
@Service
public class PublicationService {

    private final PublicationRepository publications;
    private final CampaignRepository campaigns;
    private final CampaignStateService state;
    private final OfferRepository offers;
    private final EntityManager em;

    public PublicationService(PublicationRepository publications, CampaignRepository campaigns,
                              CampaignStateService state, OfferRepository offers, EntityManager em) {
        this.publications = publications;
        this.campaigns = campaigns;
        this.state = state;
        this.offers = offers;
        this.em = em;
    }

    public record Filter(UUID campaignId, PublicationStatus status, UUID instanceId, UUID groupId, String search,
                         Instant from, Instant to) {
    }

    @Transactional(readOnly = true)
    public PublicationPage list(UUID tenantId, Filter f, int page, int size) {
        Specification<Publication> spec = (root, q, cb) -> cb.equal(root.get("tenantId"), tenantId);
        if (f.campaignId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("campaignId"), f.campaignId()));
        }
        if (f.instanceId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("instanceId"), f.instanceId()));
        }
        if (f.groupId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("groupId"), f.groupId()));
        }
        if (f.search() != null && !f.search().isBlank()) {
            String pattern = "%" + f.search().strip().toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("offerTitle")), pattern, '\\'));
        }
        if (f.from() != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(at(root, cb), f.from()));
        }
        if (f.to() != null) {
            spec = spec.and((root, q, cb) -> cb.lessThan(at(root, cb), f.to()));
        }
        Map<PublicationStatus, Long> counts = counts(spec);
        if (f.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), f.status()));
        }
        Specification<Publication> ordered = spec.and((root, q, cb) -> {
            if (q.getResultType() == Publication.class) { // a consulta de contagem não é ordenada
                q.orderBy(cb.desc(at(root, cb)), cb.desc(root.get("seq")), cb.asc(root.get("id")));
            }
            return null;
        });
        Page<Publication> result = publications.findAll(ordered,
                PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100)));
        Map<UUID, String> names = campaigns.findAllById(result.getContent().stream().map(Publication::getCampaignId)
                        .distinct().toList()).stream()
                .collect(Collectors.toMap(Campaign::getId, Campaign::getName));
        Map<UUID, UUID> images = images(result.getContent());
        return new PublicationPage(result.getContent().stream().map(p -> toResponse(p, names, images)).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize(), counts);
    }

    /** Data da publicação: a do envio; nas demais, o horário previsto (mesma regra dos relatórios). */
    private static Expression<Instant> at(Root<Publication> root, CriteriaBuilder cb) {
        return cb.coalesce(root.<Instant>get("sentAt"), root.<Instant>get("dueAt"));
    }

    private Map<PublicationStatus, Long> counts(Specification<Publication> spec) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Object[]> q = cb.createQuery(Object[].class);
        Root<Publication> root = q.from(Publication.class);
        q.multiselect(root.get("status"), cb.count(root)).where(spec.toPredicate(root, q, cb)).groupBy(root.get("status"));
        Map<PublicationStatus, Long> result = new EnumMap<>(PublicationStatus.class);
        for (PublicationStatus s : PublicationStatus.values()) {
            result.put(s, 0L);
        }
        em.createQuery(q).getResultList().forEach(r -> result.put((PublicationStatus) r[0], (Long) r[1]));
        return result;
    }

    private Map<UUID, UUID> images(List<Publication> list) {
        return offers.findAllById(list.stream().map(Publication::getOfferId).filter(Objects::nonNull).distinct().toList())
                .stream().filter(o -> o.getImageId() != null).collect(Collectors.toMap(Offer::getId, Offer::getImageId));
    }

    /** Cancela uma publicação que ainda não foi enviada. */
    @Transactional
    public PublicationResponse cancel(UUID tenantId, UUID id) {
        Publication p = publications.findByIdAndTenantId(id, tenantId).orElseThrow(() ->
                new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Publicação não encontrada."));
        if (p.getStatus() != PublicationStatus.PENDING) {
            throw new BusinessException(HttpStatus.CONFLICT, "publication-not-pending",
                    "Só publicações aguardando envio podem ser canceladas.");
        }
        p.cancel("Cancelada pelo usuário.");
        publications.flush();
        state.publicationFinished(p.getCampaignId());
        return toResponse(p, campaigns.findById(p.getCampaignId()).stream()
                .collect(Collectors.toMap(Campaign::getId, Campaign::getName)), images(List.of(p)));
    }

    private static PublicationResponse toResponse(Publication p, Map<UUID, String> campaignNames,
                                                  Map<UUID, UUID> images) {
        return new PublicationResponse(p.getId(), p.getCampaignId(), campaignNames.get(p.getCampaignId()),
                p.getRunNumber(), p.getOfferId(), p.getOfferTitle(),
                p.getOfferId() == null ? null : images.get(p.getOfferId()), p.getGroupId(), p.getGroupName(),
                p.getInstanceId(), p.getInstanceName(), p.getStatus(), p.getDueAt(), p.getSentAt(), p.getAttempts(),
                p.getErrorMessage(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
