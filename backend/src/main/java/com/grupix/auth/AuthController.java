package com.grupix.auth;

import com.grupix.auth.AuthService.Session;
import com.grupix.auth.dto.AuthDtos.ChangePasswordRequest;
import com.grupix.auth.dto.AuthDtos.ForgotPasswordRequest;
import com.grupix.auth.dto.AuthDtos.LoginRequest;
import com.grupix.auth.dto.AuthDtos.RegisterRequest;
import com.grupix.auth.dto.AuthDtos.ResetPasswordRequest;
import com.grupix.auth.dto.AuthDtos.SessionResponse;
import com.grupix.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticação")
public class AuthController {

    private final AuthService authService;
    private final RefreshCookies cookies;

    public AuthController(AuthService authService, RefreshCookies cookies) {
        this.authService = authService;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @Operation(summary = "Cria uma conta de cliente (tenant) e seu usuário administrador")
    public ResponseEntity<SessionResponse> register(@Valid @RequestBody RegisterRequest request,
                                                    HttpServletRequest http) {
        return withSession(HttpStatus.CREATED, authService.register(request, http.getRemoteAddr()));
    }

    @PostMapping("/login")
    @Operation(summary = "Entra com e-mail e senha")
    public ResponseEntity<SessionResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return withSession(HttpStatus.OK, authService.login(request, http.getRemoteAddr()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renova a sessão usando o cookie HttpOnly (rotação do refresh token)")
    public ResponseEntity<SessionResponse> refresh(
            @CookieValue(name = RefreshCookies.NAME, required = false) String refreshToken) {
        return withSession(HttpStatus.OK, authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerra a sessão atual")
    public ResponseEntity<Void> logout(@CookieValue(name = RefreshCookies.NAME, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear().toString()).build();
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Envia link de redefinição de senha (resposta idêntica exista ou não o e-mail)")
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        authService.forgotPassword(request.email(), http.getRemoteAddr());
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Define nova senha a partir do link recebido por e-mail")
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        authService.resetPassword(request.token(), request.newPassword(), http.getRemoteAddr());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Altera a senha do usuário autenticado e encerra as outras sessões")
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request,
                               @CookieValue(name = RefreshCookies.NAME, required = false) String refreshToken) {
        authService.changePassword(CurrentUser.get().userId(), request.currentPassword(), request.newPassword(),
                refreshToken);
    }

    private ResponseEntity<SessionResponse> withSession(HttpStatus status, Session session) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE,
                        cookies.create(session.refreshToken().rawToken(), session.refreshToken().expiresAt()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new SessionResponse(session.accessToken().value(), session.accessToken().expiresAt(),
                        session.user()));
    }
}
