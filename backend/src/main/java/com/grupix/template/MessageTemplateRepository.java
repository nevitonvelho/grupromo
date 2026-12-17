package com.grupix.template;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageTemplateRepository extends JpaRepository<MessageTemplate, UUID> {

    List<MessageTemplate> findAllByTenantIdOrderByDefaultTemplateDescNameAsc(UUID tenantId);

    Optional<MessageTemplate> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<MessageTemplate> findByTenantIdAndDefaultTemplateTrue(UUID tenantId);

    boolean existsByTenantIdAndNameIgnoreCase(UUID tenantId, String name);

    boolean existsByTenantId(UUID tenantId);

    /** Cria o modelo padrão da empresa, se ela ainda não tiver um (seguro sob concorrência). */
    @Modifying
    @Query(value = """
            insert into message_templates (id, tenant_id, name, body, is_default)
            values (:id, :tenantId, :name, :body, true)
            on conflict do nothing""", nativeQuery = true)
    int insertDefaultIfAbsent(@Param("id") UUID id, @Param("tenantId") UUID tenantId, @Param("name") String name,
                              @Param("body") String body);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update MessageTemplate t set t.defaultTemplate = false where t.tenantId = :tenantId and t.defaultTemplate = true")
    void clearDefault(@Param("tenantId") UUID tenantId);
}
