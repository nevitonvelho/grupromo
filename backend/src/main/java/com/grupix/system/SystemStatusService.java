package com.grupix.system;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;

/**
 * Consolida o estado dos componentes de infraestrutura a partir do Actuator.
 *
 * <p>O resultado fica em cache por {@link #CACHE_TTL} para que o endpoint público
 * não possa ser usado para sobrecarregar banco, Redis ou Evolution API.
 */
@Service
public class SystemStatusService {

    static final Duration CACHE_TTL = Duration.ofSeconds(10);

    /** Nome público do componente → caminho do contribuidor no Actuator. */
    private static final List<Map.Entry<String, String>> COMPONENTS = List.of(
            Map.entry("database", "db"),
            Map.entry("redis", "redis"),
            Map.entry("evolution", "evolution"));

    private final HealthEndpoint healthEndpoint;
    private final String version;
    private final Clock clock;
    private final AtomicReference<SystemStatusResponse> cache = new AtomicReference<>();

    @Autowired
    public SystemStatusService(HealthEndpoint healthEndpoint, ObjectProvider<BuildProperties> buildProperties) {
        this(healthEndpoint, buildProperties, Clock.systemUTC());
    }

    SystemStatusService(HealthEndpoint healthEndpoint, ObjectProvider<BuildProperties> buildProperties, Clock clock) {
        this.healthEndpoint = healthEndpoint;
        this.version = Optional.ofNullable(buildProperties.getIfAvailable())
                .map(BuildProperties::getVersion).orElse("dev");
        this.clock = clock;
    }

    public SystemStatusResponse currentStatus() {
        SystemStatusResponse cached = cache.get();
        Instant now = Instant.now(clock);
        if (cached != null && cached.checkedAt().plus(CACHE_TTL).isAfter(now)) {
            return cached;
        }
        SystemStatusResponse fresh = compute(now);
        cache.set(fresh);
        return fresh;
    }

    private SystemStatusResponse compute(Instant now) {
        Map<String, String> components = new LinkedHashMap<>();
        COMPONENTS.forEach(c -> components.put(c.getKey(), statusOf(c.getValue())));

        boolean coreUp = "UP".equals(components.get("database")) && "UP".equals(components.get("redis"));
        String overall = !coreUp ? "DOWN" : "UP".equals(components.get("evolution")) ? "UP" : "DEGRADED";
        return new SystemStatusResponse("Grupromo", version, overall, components, now);
    }

    private String statusOf(String path) {
        try {
            HealthComponent health = healthEndpoint.healthForPath(path);
            if (health == null) {
                return "UNKNOWN";
            }
            return Status.UP.equals(health.getStatus()) ? "UP" : "DOWN";
        } catch (RuntimeException ex) {
            return "DOWN";
        }
    }
}
