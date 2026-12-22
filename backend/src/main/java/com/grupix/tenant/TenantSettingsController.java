package com.grupix.tenant;

import com.grupix.audit.AuditService;
import com.grupix.media.ImageFormat;
import com.grupix.security.AuthenticatedUser;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Configurações da empresa")
public class TenantSettingsController {

    private final TenantRepository tenants;
    private final AuditService audit;

    public TenantSettingsController(TenantRepository tenants, AuditService audit) {
        this.tenants = tenants;
        this.audit = audit;
    }

    public record TenantSettings(@NotNull(message = "Escolha o formato das imagens") ImageFormat imageFormat) {
    }

    @GetMapping
    public TenantSettings get() {
        return new TenantSettings(tenants.findById(CurrentUser.requireTenantId()).orElseThrow().getImageFormat());
    }

    @PutMapping
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Transactional
    @Operation(summary = "Altera as configurações da empresa (valem para os próximos envios)")
    public TenantSettings update(@Valid @RequestBody TenantSettings request) {
        UUID tenantId = CurrentUser.requireTenantId();
        AuthenticatedUser user = CurrentUser.get();
        tenants.findById(tenantId).orElseThrow().setImageFormat(request.imageFormat());
        audit.record(tenantId, user.userId(), "TENANT_SETTINGS_UPDATED", "tenant", tenantId,
                Map.of("imageFormat", request.imageFormat().name()));
        return request;
    }
}
