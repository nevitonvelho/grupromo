package com.grupix.system;

import java.time.Instant;
import java.util.Map;

/**
 * Situação pública da plataforma. Contém apenas UP/DOWN por componente,
 * sem detalhes internos (hosts, versões de banco, mensagens de erro).
 */
public record SystemStatusResponse(
        String application,
        String version,
        String status,
        Map<String, String> components,
        Instant checkedAt) {
}
