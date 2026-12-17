package com.grupix.user.dto;

import com.grupix.user.Role;
import com.grupix.user.User;
import com.grupix.user.UserStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class UserDtos {

    private UserDtos() {
    }

    public record UserResponse(UUID id, String name, String email, Role role, UserStatus status,
                               Instant lastLoginAt, Instant createdAt) {

        public static UserResponse of(User u) {
            return new UserResponse(u.getId(), u.getName(), u.getEmail(), u.getRole(), u.getStatus(),
                    u.getLastLoginAt(), u.getCreatedAt());
        }
    }

    public record CreateUserRequest(
            @NotBlank(message = "Informe o nome") @Size(max = 120) String name,
            @NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") @Size(max = 254) String email,
            @NotBlank(message = "Informe uma senha inicial")
            @Size(min = 8, max = 72, message = "A senha deve ter entre 8 e 72 caracteres") String password,
            @NotNull(message = "Informe o perfil") Role role) {

        @Override
        public String toString() {
            return "CreateUserRequest[email=" + email + ", role=" + role + "]";
        }
    }

    public record UpdateUserRequest(
            @NotBlank(message = "Informe o nome") @Size(max = 120) String name,
            @NotNull(message = "Informe o perfil") Role role,
            @NotNull(message = "Informe a situação") UserStatus status) {
    }

    public record UpdateProfileRequest(@NotBlank(message = "Informe o nome") @Size(max = 120) String name) {
    }
}
