package com.grupix.user.dto;

import com.grupix.tenant.Tenant;
import com.grupix.user.Role;
import com.grupix.user.User;
import java.util.UUID;

/** Dados do usuário autenticado e da conta (tenant) a que pertence. */
public record MeResponse(UUID id, String name, String email, Role role, TenantSummary tenant) {

    public record TenantSummary(UUID id, String name) {
    }

    public static MeResponse of(User user, Tenant tenant) {
        return new MeResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(),
                tenant == null ? null : new TenantSummary(tenant.getId(), tenant.getName()));
    }
}
