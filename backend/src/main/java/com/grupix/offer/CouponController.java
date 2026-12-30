package com.grupix.offer;

import com.grupix.offer.dto.OfferDtos.CouponRequest;
import com.grupix.offer.dto.OfferDtos.OfferResponse;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Cadastro de cupons. Listar ({@code coupons=true}), duplicar e excluir são os das ofertas. */
@RestController
@RequestMapping("/api/v1/coupons")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Cupons")
public class CouponController {

    private final OfferService service;

    public CouponController(OfferService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Cadastra um cupom")
    public OfferResponse create(@Valid @RequestBody CouponRequest request) {
        return service.saveCoupon(CurrentUser.requireTenantId(), CurrentUser.get().userId(), null, request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Altera um cupom")
    public OfferResponse update(@PathVariable UUID id, @Valid @RequestBody CouponRequest request) {
        return service.saveCoupon(CurrentUser.requireTenantId(), CurrentUser.get().userId(), id, request);
    }
}
