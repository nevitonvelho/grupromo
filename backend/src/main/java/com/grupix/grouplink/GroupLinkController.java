package com.grupix.grouplink;

import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkDetail;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkRequest;
import com.grupix.grouplink.dto.GroupLinkDtos.GroupLinkResponse;
import com.grupix.grouplink.dto.GroupLinkDtos.LinkUpdateRequest;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/group-links")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Links de grupos")
public class GroupLinkController {

    private final GroupLinkService service;

    public GroupLinkController(GroupLinkService service) {
        this.service = service;
    }

    @GetMapping
    public List<GroupLinkResponse> list() {
        return service.list(CurrentUser.requireTenantId());
    }

    @GetMapping("/{id}")
    public GroupLinkDetail get(@PathVariable UUID id) {
        return service.get(CurrentUser.requireTenantId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Cria o link e o primeiro grupo (ou usa um grupo existente)")
    public GroupLinkDetail create(@Valid @RequestBody GroupLinkRequest request) {
        return service.create(CurrentUser.requireTenantId(), CurrentUser.get().userId(), request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Altera as configurações (valem para os próximos grupos; as de applyToExisting também para os já criados)")
    public GroupLinkDetail update(@PathVariable UUID id, @Valid @RequestBody GroupLinkRequest request) {
        return service.update(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request);
    }

    @PatchMapping("/{id}")
    public GroupLinkDetail setEnabled(@PathVariable UUID id, @Valid @RequestBody LinkUpdateRequest request) {
        return service.setEnabled(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request.enabled());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Exclui o link (os grupos continuam existindo)")
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }
}
