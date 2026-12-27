package com.grupix.store;

import com.grupix.offer.dto.OfferDtos.OfferResponse;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/offers")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Lojas")
public class OfferStoreCheckController {

    private final OfferStoreChecker checker;

    public OfferStoreCheckController(OfferStoreChecker checker) {
        this.checker = checker;
    }

    @PostMapping("/{id}/store-check")
    @Operation(summary = "Confere agora o preço e a disponibilidade na API da loja")
    public OfferResponse check(@PathVariable UUID id) {
        return checker.checkNow(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id);
    }
}
