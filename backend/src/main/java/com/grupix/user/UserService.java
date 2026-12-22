package com.grupix.user;

import com.grupix.audit.AuditService;
import com.grupix.auth.RefreshTokenService;
import com.grupix.security.AuthenticatedUser;
import com.grupix.shared.error.BusinessException;
import com.grupix.tenant.Tenant;
import com.grupix.tenant.TenantRepository;
import com.grupix.user.dto.MeResponse;
import com.grupix.user.dto.UserDtos.CreateUserRequest;
import com.grupix.user.dto.UserDtos.UpdateUserRequest;
import com.grupix.user.dto.UserDtos.UserResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Perfil do usuário e gestão dos usuários da empresa.
 * Todas as operações recebem o tenant do usuário autenticado; IDs de outro tenant resultam em 404.
 */
@Service
public class UserService {

    private final UserRepository users;
    private final TenantRepository tenants;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final AuditService audit;
    private final com.grupix.extension.ExtensionSessionRepository extensionSessions;

    public UserService(UserRepository users, TenantRepository tenants, PasswordEncoder passwordEncoder,
                       RefreshTokenService refreshTokens, AuditService audit,
                       com.grupix.extension.ExtensionSessionRepository extensionSessions) {
        this.users = users;
        this.tenants = tenants;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.audit = audit;
        this.extensionSessions = extensionSessions;
    }

    @Transactional(readOnly = true)
    public MeResponse me(AuthenticatedUser auth) {
        User user = users.findById(auth.userId()).orElseThrow(UserService::notFound);
        Tenant tenant = user.getTenantId() == null ? null : tenants.findById(user.getTenantId()).orElse(null);
        return MeResponse.of(user, tenant);
    }

    @Transactional
    public MeResponse updateProfile(AuthenticatedUser auth, String name) {
        User user = users.findById(auth.userId()).orElseThrow(UserService::notFound);
        user.setName(name.trim());
        return me(auth);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> list(UUID tenantId) {
        return users.findAllByTenantIdOrderByCreatedAtAsc(tenantId).stream().map(UserResponse::of).toList();
    }

    @Transactional
    public UserResponse create(AuthenticatedUser auth, UUID tenantId, CreateUserRequest request) {
        assertTenantRole(request.role());
        String email = User.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "email-in-use", "Já existe um usuário com este e-mail.");
        }
        User user = users.save(new User(tenantId, request.name().trim(), email,
                passwordEncoder.encode(request.password()), request.role()));
        audit.record(tenantId, auth.userId(), "USER_CREATED", "user", user.getId(), Map.of("role", request.role().name()));
        return UserResponse.of(user);
    }

    @Transactional
    public UserResponse update(AuthenticatedUser auth, UUID tenantId, UUID userId, UpdateUserRequest request) {
        assertTenantRole(request.role());
        User user = users.findByIdAndTenantId(userId, tenantId).orElseThrow(UserService::notFound);
        boolean losingAdmin = user.getRole() == Role.TENANT_ADMIN && user.isActive()
                && (request.role() != Role.TENANT_ADMIN || request.status() != UserStatus.ACTIVE);
        if (losingAdmin && user.getId().equals(auth.userId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "cannot-demote-self",
                    "Você não pode remover seu próprio acesso de administrador.");
        }
        if (losingAdmin && users.countByTenantIdAndRoleAndStatus(tenantId, Role.TENANT_ADMIN, UserStatus.ACTIVE) <= 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "last-admin",
                    "A conta precisa de pelo menos um administrador ativo.");
        }
        user.setName(request.name().trim());
        user.setRole(request.role());
        user.setStatus(request.status());
        if (request.status() == UserStatus.DISABLED) {
            refreshTokens.revokeAllForUser(user.getId(), null);
            extensionSessions.revokeAllForUser(user.getId(), java.time.Instant.now());
        }
        audit.record(tenantId, auth.userId(), "USER_UPDATED", "user", user.getId(),
                Map.of("role", request.role().name(), "status", request.status().name()));
        return UserResponse.of(user);
    }

    @Transactional
    public void delete(AuthenticatedUser auth, UUID tenantId, UUID userId) {
        User user = users.findByIdAndTenantId(userId, tenantId).orElseThrow(UserService::notFound);
        if (user.getId().equals(auth.userId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "cannot-delete-self", "Você não pode excluir seu próprio usuário.");
        }
        if (user.getRole() == Role.TENANT_ADMIN && user.isActive()
                && users.countByTenantIdAndRoleAndStatus(tenantId, Role.TENANT_ADMIN, UserStatus.ACTIVE) <= 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "last-admin",
                    "A conta precisa de pelo menos um administrador ativo.");
        }
        users.delete(user);
        audit.record(tenantId, auth.userId(), "USER_DELETED", "user", userId, null);
    }

    private static void assertTenantRole(Role role) {
        if (role == Role.SUPER_ADMIN) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "invalid-role", "Perfil inválido.");
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "not-found", "Usuário não encontrado.");
    }
}
