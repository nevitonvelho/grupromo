package com.grupix.extension;

import com.grupix.audit.AuditService;
import com.grupix.auth.AuthService;
import com.grupix.auth.dto.AuthDtos.LoginRequest;
import com.grupix.extension.ExtensionDtos.ExtensionAccessResponse;
import com.grupix.extension.ExtensionDtos.ExtensionLoginRequest;
import com.grupix.extension.ExtensionDtos.ExtensionLoginResponse;
import com.grupix.extension.ExtensionDtos.ExtensionSessionResponse;
import com.grupix.security.TokenService;
import com.grupix.shared.crypto.Tokens;
import com.grupix.shared.error.BusinessException;
import com.grupix.shared.ratelimit.RateLimiter;
import com.grupix.tenant.Tenant;
import com.grupix.user.User;
import com.grupix.user.UserRepository;
import com.grupix.user.dto.MeResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sessões da extensão do navegador. O login usa e-mail e senha (mesmas regras do painel) e devolve um
 * token opaco de longa duração, que a extensão troca por access tokens curtos com escopo restrito.
 * Assim a extensão não mexe no cookie de sessão do painel e pode ser desconectada pelo painel.
 */
@Service
public class ExtensionService {

    static final String PREFIX = "gpxe_";
    static final Duration TTL = Duration.ofDays(30);
    static final int MAX_ACTIVE_PER_USER = 5;

    private final AuthService auth;
    private final ExtensionSessionRepository sessions;
    private final UserRepository users;
    private final TokenService tokens;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final Clock clock = Clock.systemUTC();

    public ExtensionService(AuthService auth, ExtensionSessionRepository sessions, UserRepository users,
                            TokenService tokens, RateLimiter rateLimiter, AuditService audit) {
        this.auth = auth;
        this.sessions = sessions;
        this.users = users;
        this.tokens = tokens;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
    }

    @Transactional
    public ExtensionLoginResponse login(ExtensionLoginRequest r, String ip) {
        AuthService.SignIn signIn = auth.authenticate(new LoginRequest(r.email(), r.password()), ip, "EXTENSION_LOGIN");
        User user = signIn.user();
        if (user.getTenantId() == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "extension-tenant-required",
                    "A extensão funciona com contas de empresa. Entre com um usuário da empresa.");
        }
        Instant now = Instant.now(clock);
        // Mantém no máximo N extensões conectadas: a mais antiga é desconectada.
        List<ExtensionSession> active = sessions.findActiveByUser(user.getId(), now);
        active.stream().skip(MAX_ACTIVE_PER_USER - 1L).forEach(s -> s.revoke(now));

        String raw = PREFIX + Tokens.random();
        String device = r.device() == null || r.device().isBlank() ? "Navegador" : r.device().strip();
        ExtensionSession session = sessions.save(new ExtensionSession(user.getId(), user.getTenantId(),
                Tokens.sha256Hex(raw), device, now.plus(TTL)));
        return new ExtensionLoginResponse(raw, session.getExpiresAt(), MeResponse.of(user, signIn.tenant()));
    }

    /** Troca o token da extensão por um access token curto com escopo "extension". */
    @Transactional(noRollbackFor = BusinessException.class)
    public ExtensionAccessResponse access(String rawToken, String ip) {
        rateLimiter.check("extension-token-ip", ip, 120, Duration.ofMinutes(5));
        Instant now = Instant.now(clock);
        ExtensionSession session = sessions.findByTokenHashForUpdate(Tokens.sha256Hex(rawToken))
                .filter(s -> s.isUsable(now))
                .orElseThrow(ExtensionService::expired);
        User user = users.findById(session.getUserId()).orElseThrow(ExtensionService::expired);
        Tenant tenant;
        try {
            tenant = auth.assertCanSignIn(user);
        } catch (BusinessException ex) {
            session.revoke(now);
            throw ex;
        }
        session.touch(now, now.plus(TTL));
        TokenService.AccessToken access = tokens.issueAccessToken(user, TokenService.SCOPE_EXTENSION);
        return new ExtensionAccessResponse(access.value(), access.expiresAt(), MeResponse.of(user, tenant));
    }

    @Transactional
    public void logout(String rawToken) {
        sessions.findByTokenHashForUpdate(Tokens.sha256Hex(rawToken)).ifPresent(s -> {
            s.revoke(Instant.now(clock));
            audit.record(s.getTenantId(), s.getUserId(), "EXTENSION_LOGOUT", "extension_session", s.getId(), null);
        });
    }

    @Transactional(readOnly = true)
    public List<ExtensionSessionResponse> list(UUID userId) {
        return sessions.findActiveByUser(userId, Instant.now(clock)).stream().map(ExtensionSessionResponse::of)
                .toList();
    }

    @Transactional
    public void revoke(UUID tenantId, UUID userId, UUID id) {
        ExtensionSession s = sessions.findById(id).filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "not-found",
                        "Extensão conectada não encontrada."));
        s.revoke(Instant.now(clock));
        audit.record(tenantId, userId, "EXTENSION_REVOKED", "extension_session", id, null);
    }

    private static BusinessException expired() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "extension-session-expired",
                "A conexão da extensão expirou ou foi desconectada. Entre novamente.");
    }
}
