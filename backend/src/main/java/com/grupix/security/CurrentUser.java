package com.grupix.security;

import com.grupix.shared.error.BusinessException;
import com.grupix.user.Role;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Acesso ao usuário autenticado da requisição atual. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static AuthenticatedUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken token)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "unauthorized", "Autenticação necessária.");
        }
        var jwt = token.getToken();
        String tid = jwt.getClaimAsString(JwtConfig.CLAIM_TENANT);
        return new AuthenticatedUser(
                UUID.fromString(jwt.getSubject()),
                tid == null ? null : UUID.fromString(tid),
                Role.valueOf(jwt.getClaimAsString(JwtConfig.CLAIM_ROLE)));
    }

    /** Tenant do usuário autenticado; falha com 403 para usuários sem tenant (SUPER_ADMIN). */
    public static UUID requireTenantId() {
        UUID tenantId = get().tenantId();
        if (tenantId == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "tenant-required",
                    "Esta operação está disponível apenas para contas de clientes.");
        }
        return tenantId;
    }
}
