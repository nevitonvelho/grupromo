package com.grupix.integration.evolution;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Indicador de saúde da Evolution API ("evolution" em /actuator/health).
 * Não faz parte do grupo readiness: a indisponibilidade do WhatsApp não deve
 * derrubar o painel, apenas ser sinalizada.
 */
@Component("evolution")
public class EvolutionHealthIndicator implements HealthIndicator {

    private final EvolutionApiClient client;

    public EvolutionHealthIndicator(EvolutionApiClient client) {
        this.client = client;
    }

    @Override
    public Health health() {
        return client.isAvailable() ? Health.up().build() : Health.down().build();
    }
}
