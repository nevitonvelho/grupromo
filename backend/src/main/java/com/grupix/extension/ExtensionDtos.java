package com.grupix.extension;

import com.grupix.user.dto.MeResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class ExtensionDtos {

    private ExtensionDtos() {
    }

    public record ExtensionLoginRequest(
            @NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") String email,
            @NotBlank(message = "Informe a senha") @Size(max = 128) String password,
            @Size(max = 120) String device) {

        @Override
        public String toString() {
            return "ExtensionLoginRequest[email=" + email + ", password=***]";
        }
    }

    /** O token vai no corpo (não no Authorization), para não ser confundido com um JWT. */
    public record ExtensionTokenRequest(@NotBlank @Size(max = 200) String token) {

        @Override
        public String toString() {
            return "ExtensionTokenRequest[token=***]";
        }
    }

    public record ExtensionLoginResponse(String token, Instant expiresAt, MeResponse user) {
    }

    public record ExtensionAccessResponse(String accessToken, Instant expiresAt, MeResponse user) {
    }

    public record ExtensionSessionResponse(UUID id, String device, Instant createdAt, Instant lastUsedAt,
                                           Instant expiresAt) {

        static ExtensionSessionResponse of(ExtensionSession s) {
            return new ExtensionSessionResponse(s.getId(), s.getDevice(), s.getCreatedAt(), s.getLastUsedAt(),
                    s.getExpiresAt());
        }
    }
}
