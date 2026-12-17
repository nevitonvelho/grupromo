package com.grupix.whatsapp.dto;

import com.grupix.whatsapp.InstanceStatus;
import com.grupix.whatsapp.WhatsAppInstance;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class WhatsAppDtos {

    private WhatsAppDtos() {
    }

    public record CreateInstanceRequest(
            @NotBlank(message = "Informe um nome para identificar o número")
            @Size(max = 60, message = "Use no máximo 60 caracteres") String name) {
    }

    public record RenameInstanceRequest(
            @NotBlank(message = "Informe um nome")
            @Size(max = 60, message = "Use no máximo 60 caracteres") String name) {
    }

    /** Representação pública do número. Não expõe nomes técnicos nem segredos da Evolution. */
    public record InstanceResponse(UUID id, String name, InstanceStatus status, String statusReason,
                                   String phoneNumber, String profileName, Instant connectedAt,
                                   Instant lastStatusAt, Instant createdAt) {

        public static InstanceResponse of(WhatsAppInstance i) {
            return new InstanceResponse(i.getId(), i.getDisplayName(), i.getStatus(), i.getStatusReason(),
                    i.getPhoneNumber(), i.getProfileName(), i.getConnectedAt(), i.getLastStatusAt(),
                    i.getCreatedAt());
        }
    }

    /**
     * Resposta de conexão. O QR Code é temporário (expira em ~{@code expiresInSeconds}) e nunca é persistido.
     */
    public record ConnectResponse(InstanceStatus status, String qrCode, String pairingCode, int expiresInSeconds) {
    }
}
