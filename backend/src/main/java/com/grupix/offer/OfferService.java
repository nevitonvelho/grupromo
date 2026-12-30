package com.grupix.offer;

import com.grupix.audit.AuditService;
import com.grupix.media.MediaService;
import com.grupix.offer.dto.OfferDtos.CouponRequest;
import com.grupix.offer.dto.OfferDtos.OfferPage;
import com.grupix.offer.dto.OfferDtos.PriceCheckRequest;
import com.grupix.offer.dto.OfferDtos.PriceCheckResponse;
import com.grupix.offer.dto.OfferDtos.OfferRequest;
import com.grupix.offer.dto.OfferDtos.OfferResponse;
import com.grupix.shared.error.BusinessException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cadastro de ofertas. Tudo filtrado pelo tenant do token; IDs de outra empresa → 404. */
@Service
public class OfferService {

    static final int MAX_PAGE_SIZE = 100;

    private final OfferRepository repository;
    private final MediaService media;
    private final AuditService audit;

    public OfferService(OfferRepository repository, MediaService media, AuditService audit) {
        this.repository = repository;
        this.media = media;
        this.audit = audit;
    }

    public record Filter(String search, Marketplace marketplace, OfferStatus status, String category,
                         boolean unavailable, boolean coupons) {
    }

    /** Limite de uma exclusão em massa (e da seleção de todas as ofertas de um filtro). */
    public static final int MAX_BULK = 2000;

    @Transactional(readOnly = true)
    public OfferPage list(UUID tenantId, Filter filter, int page, int size) {
        Sort sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        Page<Offer> result = repository.findAll(matching(tenantId, filter),
                PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), sort));
        return new OfferPage(result.getContent().stream().map(OfferResponse::of).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize());
    }

    /** Todas as ofertas de um filtro, para selecionar além da página. */
    @Transactional(readOnly = true)
    public List<UUID> ids(UUID tenantId, Filter filter) {
        return repository.findAll(matching(tenantId, filter), PageRequest.of(0, MAX_BULK,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")))).map(Offer::getId).getContent();
    }

    private static Specification<Offer> matching(UUID tenantId, Filter filter) {
        Specification<Offer> spec = (root, q, cb) -> cb.and(cb.equal(root.get("tenantId"), tenantId),
                cb.equal(root.get("couponDeal"), filter.coupons()));
        if (filter.search() != null && !filter.search().isBlank()) {
            String pattern = "%" + filter.search().strip().toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), pattern, '\\'),
                    cb.like(cb.lower(root.get("coupon")), pattern, '\\'),
                    cb.like(cb.lower(root.get("category")), pattern, '\\')));
        }
        if (filter.marketplace() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("marketplace"), filter.marketplace()));
        }
        if (filter.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), filter.status()));
        }
        if (filter.unavailable()) {
            spec = spec.and((root, q, cb) -> cb.isNotNull(root.get("unavailableReason")));
        }
        if (filter.category() != null && !filter.category().isBlank()) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), filter.category().strip()));
        }
        return spec;
    }

    @Transactional(readOnly = true)
    public OfferResponse get(UUID tenantId, UUID id) {
        return OfferResponse.of(find(tenantId, id));
    }

    @Transactional(readOnly = true)
    public Offer require(UUID tenantId, UUID id) {
        return find(tenantId, id);
    }

    @Transactional(readOnly = true)
    public List<String> categories(UUID tenantId) {
        return repository.findCategories(tenantId);
    }

    @Transactional
    public OfferResponse create(UUID tenantId, UUID userId, OfferRequest request) {
        Offer offer = new Offer(tenantId, userId);
        apply(tenantId, offer, request);
        ProductSource source = ProductSource.of(request.sourceKey(), request.sourceUrl());
        if (source != null) {
            // Criada a partir da página da loja: o preço acabou de ser conferido.
            offer.linkSource(source);
            offer.checkedPrice(offer.getPromoPrice(), offer.getOriginalPrice(), Instant.now());
        }
        repository.save(offer);
        audit.record(tenantId, userId, "OFFER_CREATED", "offer", offer.getId(), Map.of("title", offer.getTitle()));
        return OfferResponse.of(offer);
    }

    @Transactional
    public OfferResponse update(UUID tenantId, UUID userId, UUID id, OfferRequest request) {
        Offer offer = findProduct(tenantId, id);
        apply(tenantId, offer, request);
        ProductSource source = ProductSource.of(request.sourceKey(), request.sourceUrl());
        if (source != null) {
            offer.linkSource(source);
        }
        audit.record(tenantId, userId, "OFFER_UPDATED", "offer", id, Map.of("title", offer.getTitle()));
        return OfferResponse.of(offer);
    }

    public static final String EXPIRED = "O cupom venceu.";

    /** {@code id} vazio = cupom novo. */
    @Transactional
    public OfferResponse saveCoupon(UUID tenantId, UUID userId, UUID id, CouponRequest r) {
        Offer coupon = id == null ? Offer.newCoupon(tenantId, userId) : find(tenantId, id);
        if (!coupon.isCouponDeal()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Cupom não encontrado.");
        }
        OfferStatus status = r.status() != null ? r.status() : OfferStatus.ACTIVE;
        if (status == OfferStatus.ACTIVE && r.validUntil() != null && !r.validUntil().isAfter(Instant.now())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "coupon-expired",
                    "A validade já passou. Informe uma data futura ou deixe o cupom inativo.");
        }
        String url = validateUrl(r.productUrl());
        if (r.imageId() != null) {
            media.require(tenantId, r.imageId());
        }
        coupon.update(r.title().strip(), blankToNull(r.description()), null, null, blankToNull(r.coupon()), url,
                r.marketplace() != null ? r.marketplace() : Marketplace.detect(url), null, r.imageId(), status);
        coupon.couponTerms(r.minPurchase(), r.validUntil());
        if (id == null) {
            repository.save(coupon);
        }
        audit.record(tenantId, userId, id == null ? "COUPON_CREATED" : "COUPON_UPDATED", "offer", coupon.getId(),
                Map.of("title", coupon.getTitle()));
        return OfferResponse.of(coupon);
    }

    /** Desativa os cupons que passaram da validade. */
    @Transactional
    public int expireCoupons(Instant now) {
        return repository.expireCoupons(now, EXPIRED);
    }

    @Transactional
    public OfferResponse duplicate(UUID tenantId, UUID userId, UUID id) {
        Offer source = find(tenantId, id);
        String title = source.getTitle().length() > 150 ? source.getTitle().substring(0, 150) : source.getTitle();
        Offer copy = repository.save(source.duplicate(userId, title + " (cópia)"));
        audit.record(tenantId, userId, "OFFER_DUPLICATED", "offer", copy.getId(), Map.of("from", id.toString()));
        return OfferResponse.of(copy);
    }

    /** Ofertas vinculadas a um produto da loja (mais recentes primeiro). */
    @Transactional(readOnly = true)
    public List<OfferResponse> bySource(UUID tenantId, String key) {
        if (key == null || key.isBlank()) {
            return List.of();
        }
        return repository.findTop5ByTenantIdAndSourceKeyOrderByCreatedAtDesc(tenantId, key.strip()).stream()
                .map(OfferResponse::of).toList();
    }

    /** Ofertas ativas com produto vinculado cujo preço não foi conferido nas últimas {@code hours} horas. */
    @Transactional(readOnly = true)
    public List<OfferResponse> dueForPriceCheck(UUID tenantId, int hours, int limit) {
        Instant before = Instant.now().minus(Duration.ofHours(Math.clamp(hours, 0, 24 * 30)));
        return repository.findDueForPriceCheck(tenantId, before, Limit.of(Math.clamp(limit, 1, 200))).stream()
                .map(OfferResponse::of).toList();
    }

    /**
     * Registra o preço conferido na loja. Produto indisponível desativa a oferta (sai das próximas
     * execuções das campanhas); uma oferta inativa só volta a ficar ativa com {@code reactivate}.
     */
    @Transactional
    public PriceCheckResponse checkPrice(UUID tenantId, UUID userId, UUID id, PriceCheckRequest r) {
        return checkPrice(tenantId, userId, id, r, "O produto está esgotado ou indisponível na loja.");
    }

    /** {@code userId} vazio: conferência automática, antes do envio. */
    @Transactional
    public PriceCheckResponse checkPrice(UUID tenantId, UUID userId, UUID id, PriceCheckRequest r, String unavailableReason) {
        Offer offer = findProduct(tenantId, id);
        ProductSource source = ProductSource.of(r.sourceKey(), r.sourceUrl());
        if (source != null) {
            offer.linkSource(source);
        }
        BigDecimal oldPromo = offer.getPromoPrice();
        BigDecimal oldOriginal = offer.getOriginalPrice();
        Instant now = Instant.now();
        if (!r.isAvailable()) {
            boolean deactivated = offer.getStatus() == OfferStatus.ACTIVE;
            offer.markUnavailable(unavailableReason, now);
            if (deactivated) {
                audit.record(tenantId, userId, "OFFER_UNAVAILABLE", "offer", id,
                        Map.of("title", offer.getTitle(), "reason", unavailableReason));
            }
            return new PriceCheckResponse(OfferResponse.of(offer), oldPromo, oldOriginal, false, deactivated);
        }
        if (r.promoPrice() == null) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "price-required", "Informe o preço atual.");
        }
        offer.checkedPrice(r.promoPrice(), r.originalPrice(), now);
        if (r.reactivate()) {
            offer.reactivate();
        }
        boolean changed = oldPromo.compareTo(offer.getPromoPrice()) != 0
                || !java.util.Objects.equals(normalize(oldOriginal), normalize(offer.getOriginalPrice()));
        if (changed) {
            Map<String, Object> details = new java.util.LinkedHashMap<>();
            details.put("from", oldPromo.toPlainString());
            details.put("to", offer.getPromoPrice().toPlainString());
            audit.record(tenantId, userId, "OFFER_PRICE_UPDATED", "offer", id, details);
        }
        return new PriceCheckResponse(OfferResponse.of(offer), oldPromo, oldOriginal, changed, false);
    }

    /** Oferta usada para testar a leitura da loja. */
    @Transactional(readOnly = true)
    public java.util.Optional<Offer> sample(UUID tenantId, Marketplace store) {
        return repository.findSamples(tenantId, store.name(), org.springframework.data.domain.Limit.of(1)).stream().findFirst();
    }

    private static BigDecimal normalize(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros();
    }

    /** A imagem, se não for usada por outra oferta, é apagada pela limpeza de arquivos sem uso. */
    @Transactional
    public void delete(UUID tenantId, UUID userId, UUID id) {
        Offer offer = find(tenantId, id);
        repository.delete(offer);
        audit.record(tenantId, userId, "OFFER_DELETED", "offer", id, Map.of("title", offer.getTitle()));
    }

    /** Exclui várias de uma vez. IDs de outra empresa ou já excluídos são ignorados. */
    @Transactional
    public int deleteAll(UUID tenantId, UUID userId, List<UUID> ids) {
        List<Offer> found = repository.findAllByTenantIdAndIdIn(tenantId, ids);
        found.forEach(o -> audit.record(tenantId, userId, "OFFER_DELETED", "offer", o.getId(),
                Map.of("title", o.getTitle(), "bulk", true)));
        repository.deleteAllInBatch(found);
        return found.size();
    }

    private void apply(UUID tenantId, Offer offer, OfferRequest r) {
        String url = validateUrl(r.productUrl());
        if (r.originalPrice() != null && r.promoPrice().compareTo(r.originalPrice()) >= 0) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-price",
                    "O preço antes do desconto precisa ser maior que o preço atual.");
        }
        if (r.imageId() != null) {
            media.require(tenantId, r.imageId()); // imagem de outra empresa → 404
        }
        offer.update(r.title().strip(), blankToNull(r.description()), r.originalPrice(), r.promoPrice(),
                blankToNull(r.coupon()), url, r.marketplace() != null ? r.marketplace() : Marketplace.detect(url),
                blankToNull(r.category()), r.imageId(), r.status() != null ? r.status() : OfferStatus.ACTIVE);
    }

    /** Aceita apenas links http(s) absolutos. O Grupromo nunca acessa o link (evita SSRF). */
    static String validateUrl(String raw) {
        String url = raw.strip();
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((!scheme.equals("http") && !scheme.equals("https")) || uri.getHost() == null
                    || !uri.getHost().contains(".")) {
                throw new URISyntaxException(url, "esquema ou host inválido");
            }
        } catch (URISyntaxException ex) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-url",
                    "Informe um link completo, começando com https://");
        }
        return url;
    }

    /** Cupom não tem preço: não passa pelas ações de produto. */
    private Offer findProduct(UUID tenantId, UUID id) {
        Offer offer = find(tenantId, id);
        if (offer.isCouponDeal()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Oferta não encontrada.");
        }
        return offer;
    }

    private Offer find(UUID tenantId, UUID id) {
        return repository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Oferta não encontrada."));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
