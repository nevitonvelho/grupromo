package com.grupix.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração de autenticação.
 *
 * @param jwtSecret        segredo HMAC dos access tokens (mínimo 32 bytes)
 * @param accessTokenTtl   validade do access token
 * @param refreshTokenTtl  validade do refresh token (sessão)
 * @param cookieSecure     marca o cookie de refresh como Secure (true em produção com HTTPS)
 * @param bcryptStrength   custo do BCrypt
 */
@ConfigurationProperties(prefix = "grupix.security")
public record SecurityProperties(
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        boolean cookieSecure,
        int bcryptStrength) {

    public static final String ISSUER = "grupix";

    public SecurityProperties {
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException(
                    "JWT_SECRET deve ter pelo menos 32 caracteres (gere com: openssl rand -hex 32)");
        }
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(30) : refreshTokenTtl;
        bcryptStrength = bcryptStrength <= 0 ? 12 : bcryptStrength;
    }

    @Override
    public String toString() {
        return "SecurityProperties[jwtSecret=***, accessTokenTtl=" + accessTokenTtl + "]";
    }
}
