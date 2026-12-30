package com.grupix.template;

import com.grupix.offer.Marketplace;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TemplateDtos {

    private TemplateDtos() {
    }

    public record TemplateRequest(
            @NotBlank(message = "Informe um nome") @Size(max = 60, message = "Use no máximo 60 caracteres") String name,
            @NotBlank(message = "Escreva o texto do modelo") @Size(max = 2000, message = "Use no máximo 2000 caracteres")
            String body) {
    }

    public record TemplateResponse(UUID id, String name, String body, boolean isDefault, Instant updatedAt) {

        static TemplateResponse of(MessageTemplate t) {
            return new TemplateResponse(t.getId(), t.getName(), t.getBody(), t.isDefaultTemplate(), t.getUpdatedAt());
        }
    }

    /** Oferta ainda não salva (pré-visualização no formulário). */
    public record OfferDraft(@Size(max = 160) String title, @Size(max = 2000) String description,
                             BigDecimal originalPrice, BigDecimal promoPrice, @Size(max = 60) String coupon,
                             @Size(max = 2048) String productUrl, Marketplace marketplace,
                             @Size(max = 60) String category, boolean hasImage, boolean couponDeal,
                             BigDecimal minPurchase, java.time.Instant validUntil) {
    }

    /**
     * Texto do modelo: {@code body} (em edição) ou {@code templateId} (salvo) ou, sem nenhum, o modelo padrão.
     * Oferta: {@code offerId} (salva) ou {@code offer} (rascunho) ou, sem nenhuma, uma oferta de exemplo.
     */
    public record PreviewRequest(@Size(max = 2000) String body, UUID templateId, UUID offerId, @Valid OfferDraft offer) {
    }

    public record PreviewResponse(String text, int length, int limit, boolean exceedsLimit, boolean hasImage,
                                  List<String> unknownVariables) {
    }

    public record VariableInfo(String name, String description) {
    }
}
