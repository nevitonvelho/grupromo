package com.grupix.auth.dto;

import com.grupix.user.dto.MeResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Contratos de entrada e saída da autenticação. */
public final class AuthDtos {

    private AuthDtos() {
    }

    /** Senhas: 8 a 72 caracteres (72 é o limite efetivo do BCrypt). */
    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 72;

    public record RegisterRequest(
            @NotBlank(message = "Informe o nome da empresa") @Size(max = 120) String companyName,
            @NotBlank(message = "Informe seu nome") @Size(max = 120) String name,
            @NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") @Size(max = 254) String email,
            @NotBlank(message = "Informe a senha")
            @Size(min = PASSWORD_MIN, max = PASSWORD_MAX, message = "A senha deve ter entre 8 e 72 caracteres")
            String password) {

        @Override
        public String toString() {
            return "RegisterRequest[email=" + email + ", password=***]";
        }
    }

    public record LoginRequest(
            @NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") String email,
            @NotBlank(message = "Informe a senha") @Size(max = PASSWORD_MAX) String password) {

        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=***]";
        }
    }

    public record ForgotPasswordRequest(
            @NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") String email) {
    }

    public record ResetPasswordRequest(
            @NotBlank @Size(max = 200) String token,
            @NotBlank(message = "Informe a nova senha")
            @Size(min = PASSWORD_MIN, max = PASSWORD_MAX, message = "A senha deve ter entre 8 e 72 caracteres")
            String newPassword) {

        @Override
        public String toString() {
            return "ResetPasswordRequest[***]";
        }
    }

    public record ChangePasswordRequest(
            @NotBlank(message = "Informe a senha atual") @Size(max = PASSWORD_MAX) String currentPassword,
            @NotBlank(message = "Informe a nova senha")
            @Size(min = PASSWORD_MIN, max = PASSWORD_MAX, message = "A senha deve ter entre 8 e 72 caracteres")
            String newPassword) {

        @Override
        public String toString() {
            return "ChangePasswordRequest[***]";
        }
    }

    /** Resposta de login/cadastro/refresh. O refresh token vai apenas no cookie HttpOnly. */
    public record SessionResponse(String accessToken, Instant expiresAt, MeResponse user) {
    }
}
