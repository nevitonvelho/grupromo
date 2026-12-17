package com.grupix.integration.evolution;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração da Evolution API. A {@code apiKey} é um segredo de servidor:
 * nunca deve ser serializada em respostas nem registrada em logs.
 *
 * @param webhookBaseUrl endereço pelo qual a Evolution alcança o backend (rede interna),
 *                       ex.: http://backend:8080
 */
@ConfigurationProperties(prefix = "grupix.evolution")
public record EvolutionProperties(String baseUrl, String apiKey, String webhookBaseUrl,
                                  Duration connectTimeout, Duration readTimeout) {

    public EvolutionProperties {
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(15) : readTimeout;
        webhookBaseUrl = webhookBaseUrl == null ? "" : webhookBaseUrl.replaceAll("/+$", "");
    }

    public boolean isConfigured() {
        return baseUrl != null && !baseUrl.isBlank() && apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String toString() {
        return "EvolutionProperties[baseUrl=" + baseUrl + ", apiKey=***]";
    }
}
