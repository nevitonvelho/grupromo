package com.grupix.store;

import com.grupix.offer.Marketplace;
import com.grupix.security.CurrentUser;
import com.grupix.store.StoreDtos.ConnectRequest;
import com.grupix.store.StoreDtos.ImportRequest;
import com.grupix.store.StoreDtos.IntegrationResponse;
import com.grupix.store.StoreDtos.OfferDraft;
import com.grupix.user.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/integrations")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Lojas", description = "Contas de afiliado da empresa e busca de produtos")
public class StoreIntegrationController {

    private final StoreIntegrationService service;

    public StoreIntegrationController(StoreIntegrationService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lojas disponíveis e situação da conexão")
    public List<IntegrationResponse> list() {
        return service.list(CurrentUser.requireTenantId(), CurrentUser.get().role() == Role.TENANT_ADMIN);
    }

    @PutMapping("/{marketplace}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Testa e salva as credenciais da loja")
    public IntegrationResponse connect(@PathVariable Marketplace marketplace, @Valid @RequestBody ConnectRequest request) {
        return service.connect(CurrentUser.requireTenantId(), CurrentUser.get().userId(), marketplace, request);
    }

    @PostMapping("/{marketplace}/test")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Testa de novo as credenciais salvas")
    public IntegrationResponse test(@PathVariable Marketplace marketplace) {
        return service.test(CurrentUser.requireTenantId(), marketplace);
    }

    @DeleteMapping("/{marketplace}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desconecta a loja e apaga as credenciais")
    public void disconnect(@PathVariable Marketplace marketplace) {
        service.disconnect(CurrentUser.requireTenantId(), CurrentUser.get().userId(), marketplace);
    }

    @GetMapping("/{marketplace}/products")
    @Operation(summary = "Busca produtos por palavras ou pelo link do produto")
    public StorePage search(@PathVariable Marketplace marketplace, @RequestParam String q,
                            @RequestParam(defaultValue = "1") int page) {
        return service.search(CurrentUser.requireTenantId(), marketplace, q, page);
    }

    @PostMapping("/{marketplace}/products/import")
    @Operation(summary = "Prepara uma oferta a partir do produto (não cadastra)")
    public OfferDraft importProduct(@PathVariable Marketplace marketplace, @Valid @RequestBody ImportRequest request) {
        return service.importProduct(CurrentUser.requireTenantId(), CurrentUser.get().userId(), marketplace,
                request.key());
    }
}
