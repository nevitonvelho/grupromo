package com.grupix.offer;

import com.grupix.offer.dto.OfferDtos.BulkDeleteRequest;
import com.grupix.offer.dto.OfferDtos.BulkDeleteResponse;
import com.grupix.offer.dto.OfferDtos.MarketplaceOption;
import com.grupix.offer.dto.OfferDtos.OfferPage;
import com.grupix.offer.dto.OfferDtos.OfferRequest;
import com.grupix.offer.dto.OfferDtos.PriceCheckRequest;
import com.grupix.offer.dto.OfferDtos.PriceCheckResponse;
import com.grupix.offer.dto.OfferDtos.OfferResponse;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/api/v1/offers")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Ofertas")
public class OfferController {

    private final OfferService service;

    public OfferController(OfferService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lista as ofertas (mais recentes primeiro)")
    public OfferPage list(@RequestParam(required = false) String search,
                          @RequestParam(required = false) Marketplace marketplace,
                          @RequestParam(required = false) OfferStatus status,
                          @RequestParam(required = false) String category,
                          @RequestParam(defaultValue = "false") boolean unavailable,
                          @RequestParam(defaultValue = "false") boolean coupons,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        return service.list(CurrentUser.requireTenantId(),
                new OfferService.Filter(search, marketplace, status, category, unavailable, coupons), page, size);
    }

    @GetMapping("/ids")
    @Operation(summary = "IDs de todas as ofertas de um filtro (até 2000), para ações em massa")
    public List<UUID> ids(@RequestParam(required = false) String search,
                          @RequestParam(required = false) Marketplace marketplace,
                          @RequestParam(required = false) OfferStatus status,
                          @RequestParam(required = false) String category,
                          @RequestParam(defaultValue = "false") boolean unavailable,
                          @RequestParam(defaultValue = "false") boolean coupons) {
        return service.ids(CurrentUser.requireTenantId(),
                new OfferService.Filter(search, marketplace, status, category, unavailable, coupons));
    }

    @PostMapping("/bulk-delete")
    @Operation(summary = "Exclui várias ofertas de uma vez")
    public BulkDeleteResponse deleteAll(@Valid @RequestBody BulkDeleteRequest request) {
        return new BulkDeleteResponse(service.deleteAll(CurrentUser.requireTenantId(), CurrentUser.get().userId(), request.ids()));
    }

    @GetMapping("/marketplaces")
    @Operation(summary = "Lojas disponíveis")
    public List<MarketplaceOption> marketplaces() {
        return Arrays.stream(Marketplace.values()).map(m -> new MarketplaceOption(m, m.label())).toList();
    }

    @GetMapping("/categories")
    @Operation(summary = "Categorias já usadas pela empresa")
    public List<String> categories() {
        return service.categories(CurrentUser.requireTenantId());
    }

    @GetMapping("/by-source")
    @Operation(summary = "Ofertas vinculadas a um produto da loja (chave da extensão)")
    public List<OfferResponse> bySource(@RequestParam String key) {
        return service.bySource(CurrentUser.requireTenantId(), key);
    }

    @GetMapping("/price-check")
    @Operation(summary = "Ofertas ativas com produto vinculado e preço não conferido há N horas")
    public List<OfferResponse> dueForPriceCheck(@RequestParam(defaultValue = "24") int olderThanHours,
                                                @RequestParam(defaultValue = "50") int limit) {
        return service.dueForPriceCheck(CurrentUser.requireTenantId(), olderThanHours, limit);
    }

    @PostMapping("/{id}/price")
    @Operation(summary = "Registra o preço conferido na loja (ou indisponível, que desativa a oferta)")
    public PriceCheckResponse checkPrice(@PathVariable UUID id, @Valid @RequestBody PriceCheckRequest request) {
        return service.checkPrice(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request);
    }

    @GetMapping("/{id}")
    public OfferResponse get(@PathVariable UUID id) {
        return service.get(CurrentUser.requireTenantId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OfferResponse create(@Valid @RequestBody OfferRequest request) {
        return service.create(CurrentUser.requireTenantId(), CurrentUser.get().userId(), request);
    }

    @PutMapping("/{id}")
    public OfferResponse update(@PathVariable UUID id, @Valid @RequestBody OfferRequest request) {
        return service.update(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferResponse duplicate(@PathVariable UUID id) {
        return service.duplicate(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }
}
