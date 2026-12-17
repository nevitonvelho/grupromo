package com.grupix.whatsapp;

import com.grupix.security.CurrentUser;
import com.grupix.whatsapp.dto.WhatsAppDtos.ConnectResponse;
import com.grupix.whatsapp.dto.WhatsAppDtos.CreateInstanceRequest;
import com.grupix.whatsapp.dto.WhatsAppDtos.InstanceResponse;
import com.grupix.whatsapp.dto.WhatsAppDtos.RenameInstanceRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/whatsapp/instances")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "WhatsApp", description = "Números conectados")
public class WhatsAppInstanceController {

    private final WhatsAppInstanceService service;

    public WhatsAppInstanceController(WhatsAppInstanceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lista os números da conta")
    public List<InstanceResponse> list() {
        return service.list(CurrentUser.requireTenantId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Adiciona um número (cria a instância de conexão)")
    public InstanceResponse create(@Valid @RequestBody CreateInstanceRequest request) {
        return service.create(CurrentUser.get(), CurrentUser.requireTenantId(), request.name());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhes de um número")
    public InstanceResponse get(@PathVariable UUID id) {
        return service.get(CurrentUser.requireTenantId(), id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Renomeia um número")
    public InstanceResponse rename(@PathVariable UUID id, @Valid @RequestBody RenameInstanceRequest request) {
        return service.rename(CurrentUser.get(), CurrentUser.requireTenantId(), id, request.name());
    }

    @PostMapping("/{id}/connect")
    @Operation(summary = "Gera o QR Code para conectar (temporário, não armazenado)")
    public ResponseEntity<ConnectResponse> connect(@PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.connect(CurrentUser.requireTenantId(), id));
    }

    @PostMapping("/{id}/sync")
    @Operation(summary = "Atualiza o status consultando o serviço de WhatsApp")
    public InstanceResponse sync(@PathVariable UUID id) {
        return service.syncState(CurrentUser.requireTenantId(), id);
    }

    @PostMapping("/{id}/disconnect")
    @Operation(summary = "Desconecta o WhatsApp deste número")
    public InstanceResponse disconnect(@PathVariable UUID id) {
        return service.disconnect(CurrentUser.get(), CurrentUser.requireTenantId(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Exclui o número")
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.get(), CurrentUser.requireTenantId(), id);
    }
}
