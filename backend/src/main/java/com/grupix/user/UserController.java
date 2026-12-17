package com.grupix.user;

import com.grupix.security.CurrentUser;
import com.grupix.user.dto.MeResponse;
import com.grupix.user.dto.UserDtos.CreateUserRequest;
import com.grupix.user.dto.UserDtos.UpdateProfileRequest;
import com.grupix.user.dto.UserDtos.UpdateUserRequest;
import com.grupix.user.dto.UserDtos.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Usuários")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping("/me")
    @Operation(summary = "Dados do usuário autenticado")
    public MeResponse me() {
        return service.me(CurrentUser.get());
    }

    @PutMapping("/me")
    @Operation(summary = "Atualiza o perfil do usuário autenticado")
    public MeResponse updateMe(@Valid @RequestBody UpdateProfileRequest request) {
        return service.updateProfile(CurrentUser.get(), request.name());
    }

    @GetMapping("/users")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Lista os usuários da empresa")
    public List<UserResponse> list() {
        return service.list(CurrentUser.requireTenantId());
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Cria um usuário na empresa")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return service.create(CurrentUser.get(), CurrentUser.requireTenantId(), request);
    }

    @PutMapping("/users/{id}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Atualiza nome, perfil e situação de um usuário da empresa")
    public UserResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return service.update(CurrentUser.get(), CurrentUser.requireTenantId(), id, request);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    @Operation(summary = "Exclui um usuário da empresa")
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.get(), CurrentUser.requireTenantId(), id);
    }
}
