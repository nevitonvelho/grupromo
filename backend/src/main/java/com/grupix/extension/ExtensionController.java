package com.grupix.extension;

import com.grupix.extension.ExtensionDtos.ExtensionAccessResponse;
import com.grupix.extension.ExtensionDtos.ExtensionLoginRequest;
import com.grupix.extension.ExtensionDtos.ExtensionLoginResponse;
import com.grupix.extension.ExtensionDtos.ExtensionSessionResponse;
import com.grupix.extension.ExtensionDtos.ExtensionTokenRequest;
import com.grupix.security.AuthenticatedUser;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/extension")
@Tag(name = "Extensão do navegador")
public class ExtensionController {

    private final ExtensionService service;

    public ExtensionController(ExtensionService service) {
        this.service = service;
    }

    @PostMapping("/login")
    @Operation(summary = "Conecta a extensão com e-mail e senha; devolve o token da extensão")
    public ExtensionLoginResponse login(@Valid @RequestBody ExtensionLoginRequest request, HttpServletRequest http) {
        return service.login(request, http.getRemoteAddr());
    }

    @PostMapping("/token")
    @Operation(summary = "Troca o token da extensão por um access token curto (escopo extension)")
    public ExtensionAccessResponse token(@Valid @RequestBody ExtensionTokenRequest request, HttpServletRequest http) {
        return service.access(request.token(), http.getRemoteAddr());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desconecta a extensão")
    public void logout(@Valid @RequestBody ExtensionTokenRequest request) {
        service.logout(request.token());
    }

    @GetMapping("/sessions")
    @Operation(summary = "Extensões conectadas à conta do usuário")
    public List<ExtensionSessionResponse> sessions() {
        return service.list(CurrentUser.get().userId());
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desconecta uma extensão")
    public void revoke(@PathVariable UUID id) {
        AuthenticatedUser user = CurrentUser.get();
        service.revoke(user.tenantId(), user.userId(), id);
    }
}
