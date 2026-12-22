package com.grupix.security;

import com.grupix.user.User;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Emite access tokens de curta duração. */
@Service
public class TokenService {

    public record AccessToken(String value, Instant expiresAt) {
    }

    private final JwtEncoder encoder;
    private final SecurityProperties properties;
    private final Clock clock = Clock.systemUTC();

    public TokenService(JwtEncoder encoder, SecurityProperties properties) {
        this.encoder = encoder;
        this.properties = properties;
    }

    /** Escopo dos tokens da extensão do navegador: só as rotas de {@code ExtensionScope}. */
    public static final String SCOPE_EXTENSION = "extension";

    public AccessToken issueAccessToken(User user) {
        return issueAccessToken(user, null);
    }

    public AccessToken issueAccessToken(User user, String scope) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(properties.accessTokenTtl());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(SecurityProperties.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(JwtConfig.CLAIM_ROLE, user.getRole().name());
        if (scope != null) {
            claims.claim(JwtConfig.CLAIM_SCOPE, scope);
        }
        if (user.getTenantId() != null) {
            claims.claim(JwtConfig.CLAIM_TENANT, user.getTenantId().toString());
        }
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
        return new AccessToken(token, expiresAt);
    }
}
