package com.grupix.auth;

import com.grupix.security.SecurityProperties;
import com.grupix.shared.crypto.Tokens;
import com.grupix.shared.error.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refresh tokens opacos com rotação a cada uso e detecção de reuso.
 *
 * <p>Se um token já rotacionado for apresentado novamente depois da janela de tolerância,
 * consideramos que ele vazou e revogamos toda a família (todas as sessões derivadas).
 * A janela de tolerância cobre requisições concorrentes legítimas (duas abas, por exemplo).
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    static final Duration REUSE_GRACE = Duration.ofSeconds(30);

    /** Resultado de uma emissão/rotação: o valor bruto vai apenas para o cookie. */
    public record IssuedToken(UUID userId, UUID familyId, String rawToken, Instant expiresAt) {
    }

    private final RefreshTokenRepository repository;
    private final SecurityProperties properties;
    private final Clock clock = Clock.systemUTC();

    public RefreshTokenService(RefreshTokenRepository repository, SecurityProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional
    public IssuedToken issue(UUID userId) {
        return issue(userId, UUID.randomUUID());
    }

    /** Lança 401 em token inválido; a revogação por reuso é persistida mesmo assim (noRollbackFor). */
    @Transactional(noRollbackFor = BusinessException.class)
    public IssuedToken rotate(String rawToken) {
        Instant now = Instant.now(clock);
        RefreshToken current = repository.findByTokenHashForUpdate(Tokens.sha256Hex(rawToken))
                .orElseThrow(RefreshTokenService::invalid);

        if (current.isRevoked()) {
            if (current.getRevokedAt().plus(REUSE_GRACE).isBefore(now)) {
                log.warn("Reuso de refresh token detectado; revogando a família da sessão");
                repository.revokeFamily(current.getFamilyId(), now);
            }
            throw invalid();
        }
        if (current.getExpiresAt().isBefore(now)) {
            throw invalid();
        }
        current.revoke(now);
        return issue(current.getUserId(), current.getFamilyId());
    }

    /** Encerra a sessão associada ao token (logout). */
    @Transactional
    public void revokeFamilyOf(String rawToken) {
        repository.findByTokenHash(Tokens.sha256Hex(rawToken))
                .ifPresent(t -> repository.revokeFamily(t.getFamilyId(), Instant.now(clock)));
    }

    /** Família da sessão atual, se o token for válido. */
    @Transactional(readOnly = true)
    public Optional<UUID> familyOf(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return repository.findByTokenHash(Tokens.sha256Hex(rawToken)).map(RefreshToken::getFamilyId);
    }

    /** Revoga todas as sessões do usuário, opcionalmente preservando a sessão atual. */
    @Transactional
    public void revokeAllForUser(UUID userId, UUID keepFamily) {
        repository.revokeAllForUser(userId, keepFamily, Instant.now(clock));
    }

    private IssuedToken issue(UUID userId, UUID familyId) {
        String raw = Tokens.random();
        Instant expiresAt = Instant.now(clock).plus(properties.refreshTokenTtl());
        repository.save(new RefreshToken(userId, familyId, Tokens.sha256Hex(raw), expiresAt));
        return new IssuedToken(userId, familyId, raw, expiresAt);
    }

    private static BusinessException invalid() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "session-expired",
                "Sua sessão expirou. Entre novamente.");
    }
}
