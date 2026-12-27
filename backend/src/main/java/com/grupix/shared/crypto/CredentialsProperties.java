package com.grupix.shared.crypto;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chave que cifra as credenciais de terceiros guardadas no banco. Trocá-la torna ilegíveis as
 * credenciais já salvas (cada empresa precisa conectar as lojas de novo).
 */
@ConfigurationProperties(prefix = "grupix.credentials")
public record CredentialsProperties(String key) {

    public CredentialsProperties {
        if (key == null || key.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException(
                    "CREDENTIALS_KEY deve ter pelo menos 32 caracteres (gere com: openssl rand -hex 32)");
        }
    }

    @Override
    public String toString() {
        return "CredentialsProperties[key=***]";
    }
}
