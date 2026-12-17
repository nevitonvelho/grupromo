package com.grupix.auth;

import com.grupix.security.SecurityProperties;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Cookie do refresh token: HttpOnly (inacessível ao JavaScript), SameSite=Strict
 * (não enviado em requisições de outros sites) e restrito ao caminho /api/v1/auth.
 */
@Component
public class RefreshCookies {

    public static final String NAME = "grupix_rt";
    public static final String PATH = "/api/v1/auth";

    private final SecurityProperties properties;

    public RefreshCookies(SecurityProperties properties) {
        this.properties = properties;
    }

    public ResponseCookie create(String rawToken, Instant expiresAt) {
        return base(rawToken).maxAge(Duration.between(Instant.now(), expiresAt)).build();
    }

    public ResponseCookie clear() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Strict")
                .path(PATH);
    }
}
