package com.grupix.group;

import com.grupix.group.dto.GroupDtos.BulkUpdateRequest;
import com.grupix.group.dto.GroupDtos.BulkUpdateResponse;
import com.grupix.group.dto.GroupDtos.GroupPage;
import com.grupix.group.dto.GroupDtos.GroupResponse;
import com.grupix.group.dto.GroupDtos.SyncOverviewResponse;
import com.grupix.group.dto.GroupDtos.UpdateGroupRequest;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/groups")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Grupos", description = "Grupos do WhatsApp sincronizados")
public class GroupController {

    private final GroupService service;
    private final GroupSyncService syncService;

    public GroupController(GroupService service, GroupSyncService syncService) {
        this.service = service;
        this.syncService = syncService;
    }

    @GetMapping
    @Operation(summary = "Lista os grupos (favoritos primeiro, depois por nome)")
    public GroupPage list(@RequestParam(required = false) String search,
                          @RequestParam(required = false) UUID instanceId,
                          @RequestParam(required = false) Boolean favorite,
                          @RequestParam(required = false) Boolean active,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        return service.list(CurrentUser.requireTenantId(),
                new GroupService.Filter(search, instanceId, favorite, active), page, size);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Favorita e/ou ativa/desativa um grupo para publicações")
    public GroupResponse update(@PathVariable UUID id, @RequestBody UpdateGroupRequest request) {
        return service.update(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id,
                request.active(), request.favorite());
    }

    @PatchMapping
    @Operation(summary = "Aplica a mesma alteração a vários grupos")
    public BulkUpdateResponse bulkUpdate(@Valid @RequestBody BulkUpdateRequest request) {
        return service.bulkUpdate(CurrentUser.requireTenantId(), CurrentUser.get().userId(), request.ids(),
                request.active(), request.favorite());
    }

    @GetMapping("/sync")
    @Operation(summary = "Situação da sincronização de grupos de cada número")
    public SyncOverviewResponse syncStatus() {
        return service.syncOverview(CurrentUser.requireTenantId());
    }

    @PostMapping("/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Atualiza a lista de grupos dos números conectados (em segundo plano)")
    public SyncOverviewResponse sync(@RequestParam(required = false) UUID instanceId) {
        UUID tenantId = CurrentUser.requireTenantId();
        syncService.requestForTenant(tenantId, instanceId);
        return service.syncOverview(tenantId);
    }
}
