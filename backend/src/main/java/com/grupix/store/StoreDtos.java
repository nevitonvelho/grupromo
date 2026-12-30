package com.grupix.store;

import com.grupix.offer.Marketplace;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class StoreDtos {

    private StoreDtos() {
    }

    /** Situação de uma loja. O segredo nunca é devolvido; {@code credentialId}, só para administradores. */
    public record IntegrationResponse(Marketplace marketplace, String label, boolean connected, String credentialId,
                                      String credentialVersion, String partnerTag, String lastError,
                                      Instant verifiedAt) {
    }

    public record ConnectRequest(
            @NotBlank(message = "Informe o identificador da credencial")
            @Size(max = 200, message = "Use no máximo 200 caracteres") String credentialId,
            /** Em branco mantém o segredo salvo, se o identificador não mudou. */
            @Size(max = 16000, message = "Use no máximo 16000 caracteres") String secret,
            @Size(max = 10) String credentialVersion,
            @Size(max = 64, message = "Use no máximo 64 caracteres") String partnerTag) {

        @Override
        public String toString() {
            return "ConnectRequest[***]";
        }
    }

    public record ImportRequest(@NotBlank(message = "Escolha um produto") @Size(max = 80) String key) {
    }

    /** Dados para preencher o formulário de nova oferta; nada é cadastrado até o usuário salvar. */
    public record OfferDraft(String title, BigDecimal promoPrice, BigDecimal originalPrice, String productUrl,
                             Marketplace marketplace, UUID imageId, String sourceKey, String sourceUrl,
                             String priceNote, boolean alreadyRegistered) {
    }
}
