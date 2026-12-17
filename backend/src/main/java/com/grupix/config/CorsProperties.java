package com.grupix.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Origens autorizadas a chamar a API a partir do navegador.
 * Lista explícita: curingas não são aceitos (ver {@link SecurityConfig}).
 */
@ConfigurationProperties(prefix = "grupix.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        if (allowedOrigins.contains("*")) {
            throw new IllegalArgumentException("grupix.cors.allowed-origins não aceita '*'");
        }
    }
}
