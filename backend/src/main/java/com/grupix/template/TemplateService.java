package com.grupix.template;

import com.grupix.offer.Marketplace;
import com.grupix.offer.Offer;
import com.grupix.offer.OfferService;
import com.grupix.shared.error.BusinessException;
import com.grupix.template.MessageRenderer.OfferData;
import com.grupix.template.TemplateDtos.OfferDraft;
import com.grupix.template.TemplateDtos.PreviewRequest;
import com.grupix.template.TemplateDtos.PreviewResponse;
import com.grupix.template.TemplateDtos.TemplateResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Modelos de mensagem da empresa e pré-visualização do texto publicado. */
@Service
public class TemplateService {

    static final String DEFAULT_NAME = "Padrão";
    static final String DEFAULT_BODY = """
            🔥 *OFERTA IMPERDÍVEL!*

            *{titulo}*

            De ~R$ {preco_original}~
            Por *R$ {preco_promocional}*
            📉 {desconto}% de desconto

            🎟️ Cupom: *{cupom}*

            🛒 Confira aqui:
            {link}""";

    /** Texto dos cupons quando o modelo escolhido é de produto (não usa {compra_minima} nem {validade}). */
    static final String COUPON_BODY = """
            🎟️ *CUPOM {marketplace}*

            *{titulo}*
            🛍️ Em compras a partir de R$ {compra_minima}

            🔑 Código: *{cupom}*
            ⏰ Válido até {validade}

            {descricao}

            👉 Use aqui:
            {link}

            _Sujeito à disponibilidade e às regras da loja._""";

    static final OfferData SAMPLE = new OfferData("Fone de Ouvido Bluetooth com Cancelamento de Ruído",
            "Bateria para 30 horas e estojo de recarga.", new BigDecimal("299.90"), new BigDecimal("179.90"), 40,
            "FONE40", "https://www.exemplo.com.br/produto/123", Marketplace.AMAZON.label(), "Eletrônicos");

    private final MessageTemplateRepository repository;
    private final OfferService offers;

    public TemplateService(MessageTemplateRepository repository, OfferService offers) {
        this.repository = repository;
        this.offers = offers;
    }

    /** Lista os modelos; a empresa sem nenhum modelo recebe o modelo padrão. */
    @Transactional
    public List<TemplateResponse> list(UUID tenantId) {
        if (!repository.existsByTenantId(tenantId)) {
            repository.insertDefaultIfAbsent(UUID.randomUUID(), tenantId, DEFAULT_NAME, DEFAULT_BODY);
        }
        return repository.findAllByTenantIdOrderByDefaultTemplateDescNameAsc(tenantId).stream()
                .map(TemplateResponse::of).toList();
    }

    @Transactional
    public TemplateResponse create(UUID tenantId, String rawName, String body) {
        String name = rawName.strip();
        validateBody(body);
        if (repository.existsByTenantIdAndNameIgnoreCase(tenantId, name)) {
            throw nameInUse();
        }
        boolean first = !repository.existsByTenantId(tenantId);
        return TemplateResponse.of(repository.save(new MessageTemplate(tenantId, name, body.strip(), first)));
    }

    @Transactional
    public TemplateResponse update(UUID tenantId, UUID id, String rawName, String body) {
        MessageTemplate template = find(tenantId, id);
        String name = rawName.strip();
        validateBody(body);
        if (!template.getName().equalsIgnoreCase(name) && repository.existsByTenantIdAndNameIgnoreCase(tenantId, name)) {
            throw nameInUse();
        }
        template.setName(name);
        template.setBody(body.strip());
        return TemplateResponse.of(template);
    }

    @Transactional
    public TemplateResponse makeDefault(UUID tenantId, UUID id) {
        find(tenantId, id);
        repository.clearDefault(tenantId);
        MessageTemplate template = find(tenantId, id);
        template.setDefaultTemplate(true);
        return TemplateResponse.of(template);
    }

    @Transactional
    public void delete(UUID tenantId, UUID id) {
        MessageTemplate template = find(tenantId, id);
        if (template.isDefaultTemplate()) {
            throw new BusinessException(HttpStatus.CONFLICT, "default-template",
                    "Este é o modelo padrão. Defina outro modelo como padrão antes de excluí-lo.");
        }
        repository.delete(template);
    }

    @Transactional
    public PreviewResponse preview(UUID tenantId, PreviewRequest request) {
        String body;
        if (request.body() != null) {
            body = request.body();
        } else if (request.templateId() != null) {
            body = find(tenantId, request.templateId()).getBody();
        } else {
            body = defaultBody(tenantId);
        }
        OfferData data;
        boolean hasImage;
        boolean coupon = false;
        if (request.offerId() != null) {
            Offer offer = offers.require(tenantId, request.offerId());
            data = toData(offer);
            coupon = offer.isCouponDeal();
            hasImage = offer.getImageId() != null;
        } else if (request.offer() != null) {
            data = toData(request.offer());
            coupon = request.offer().couponDeal();
            hasImage = request.offer().hasImage();
        } else {
            data = SAMPLE;
            hasImage = true;
        }
        String text = MessageRenderer.render(bodyFor(body, coupon), data);
        int limit = hasImage ? MessageRenderer.CAPTION_LIMIT : MessageRenderer.TEXT_LIMIT;
        return new PreviewResponse(text, text.length(), limit, text.length() > limit, hasImage,
                List.copyOf(MessageRenderer.unknownVariables(body)));
    }

    /** Texto final de uma oferta salva com um modelo (usado também pelas campanhas). */
    @Transactional
    public String render(UUID tenantId, UUID templateId, Offer offer) {
        String body = templateId != null ? find(tenantId, templateId).getBody() : defaultBody(tenantId);
        return text(body, offer);
    }

    /** Texto de uma oferta ou cupom com o modelo da campanha. */
    public static String text(String body, Offer offer) {
        return MessageRenderer.render(bodyFor(body, offer.isCouponDeal()), toData(offer));
    }

    private static String bodyFor(String body, boolean coupon) {
        return coupon && !body.contains("{compra_minima}") && !body.contains("{validade}") ? COUPON_BODY : body;
    }

    private static OfferData toData(Offer o) {
        return new OfferData(o.getTitle(), o.getDescription(), o.getOriginalPrice(), o.getPromoPrice(),
                o.discountPercent(), o.getCoupon(), o.getProductUrl(), o.getMarketplace().label(), o.getCategory(),
                o.getMinPurchase(), o.getValidUntil());
    }

    private static OfferData toData(OfferDraft d) {
        Integer discount = null;
        if (d.originalPrice() != null && d.promoPrice() != null && d.originalPrice().signum() > 0
                && d.promoPrice().compareTo(d.originalPrice()) < 0) {
            discount = d.originalPrice().subtract(d.promoPrice()).multiply(BigDecimal.valueOf(100))
                    .divide(d.originalPrice(), 0, RoundingMode.DOWN).intValue();
        }
        Marketplace marketplace = d.marketplace() != null ? d.marketplace()
                : d.productUrl() != null ? Marketplace.detect(d.productUrl()) : null;
        return new OfferData(d.title(), d.description(), d.originalPrice(), d.promoPrice(), discount, d.coupon(),
                d.productUrl(), marketplace == null ? null : marketplace.label(), d.category(),
                d.minPurchase(), d.validUntil());
    }

    private String defaultBody(UUID tenantId) {
        return repository.findByTenantIdAndDefaultTemplateTrue(tenantId).map(MessageTemplate::getBody)
                .orElse(DEFAULT_BODY);
    }

    private static void validateBody(String body) {
        Set<String> unknown = MessageRenderer.unknownVariables(body);
        if (!unknown.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "unknown-variable",
                    "Variável desconhecida: {" + String.join("}, {", unknown) + "}. Use as variáveis da lista.");
        }
    }

    private MessageTemplate find(UUID tenantId, UUID id) {
        return repository.findByIdAndTenantId(id, tenantId).orElseThrow(() ->
                new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Modelo não encontrado."));
    }

    private static BusinessException nameInUse() {
        return new BusinessException(HttpStatus.CONFLICT, "template-name-in-use", "Já existe um modelo com este nome.");
    }
}
