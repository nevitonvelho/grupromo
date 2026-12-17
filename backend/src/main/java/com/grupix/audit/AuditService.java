package com.grupix.audit;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registro de operações importantes. Nunca inclua senhas, tokens ou segredos em {@code details}.
 */
@Service
public class AuditService {

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(UUID tenantId, UUID userId, String action, String entityType, UUID entityId,
                       Map<String, Object> details) {
        repository.save(new AuditLog(tenantId, userId, action, entityType, entityId, details, null));
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(UUID tenantId, UUID userId, String action, String entityType, UUID entityId,
                       Map<String, Object> details, String ip) {
        repository.save(new AuditLog(tenantId, userId, action, entityType, entityId, details, ip));
    }
}
