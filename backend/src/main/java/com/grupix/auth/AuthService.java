package com.grupix.auth;

import com.grupix.audit.AuditService;
import com.grupix.auth.RefreshTokenService.IssuedToken;
import com.grupix.auth.dto.AuthDtos.LoginRequest;
import com.grupix.auth.dto.AuthDtos.RegisterRequest;
import com.grupix.security.TokenService;
import com.grupix.security.TokenService.AccessToken;
import com.grupix.shared.crypto.Tokens;
import com.grupix.shared.error.BusinessException;
import com.grupix.shared.mail.MailService;
import com.grupix.extension.ExtensionSessionRepository;
import com.grupix.shared.ratelimit.RateLimiter;
import com.grupix.tenant.Tenant;
import com.grupix.tenant.TenantRepository;
import com.grupix.user.Role;
import com.grupix.user.User;
import com.grupix.user.UserRepository;
import com.grupix.user.dto.MeResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cadastro, login, renovação de sessão e recuperação de senha. */
@Service
public class AuthService {

    static final Duration RESET_TOKEN_TTL = Duration.ofHours(1);

    /** Sessão completa: access token (corpo da resposta) + refresh token (cookie). */
    public record Session(AccessToken accessToken, IssuedToken refreshToken, MeResponse user) {
    }

    private final UserRepository users;
    private final TenantRepository tenants;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final RateLimiter rateLimiter;
    private final ExtensionSessionRepository extensionSessions;
    private final MailService mailService;
    private final AuditService audit;
    private final String publicUrl;
    private final String dummyHash;
    private final Clock clock = Clock.systemUTC();

    public AuthService(UserRepository users, TenantRepository tenants, PasswordEncoder passwordEncoder,
                       TokenService tokenService, RefreshTokenService refreshTokens,
                       PasswordResetTokenRepository resetTokens, RateLimiter rateLimiter,
                       ExtensionSessionRepository extensionSessions, MailService mailService,
                       AuditService audit, @Value("${grupix.app.public-url}") String publicUrl) {
        this.users = users;
        this.tenants = tenants;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.rateLimiter = rateLimiter;
        this.extensionSessions = extensionSessions;
        this.mailService = mailService;
        this.audit = audit;
        this.publicUrl = publicUrl.replaceAll("/+$", "");
        // Usado para igualar o tempo de resposta quando o e-mail não existe (evita enumeração).
        this.dummyHash = passwordEncoder.encode(Tokens.random());
    }

    @Transactional
    public Session register(RegisterRequest request, String ip) {
        rateLimiter.check("register-ip", ip, 5, Duration.ofHours(1));
        String email = User.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "email-in-use",
                    "Já existe uma conta com este e-mail. Tente entrar ou recuperar a senha.");
        }
        Tenant tenant = tenants.save(new Tenant(request.companyName().trim()));
        User user = new User(tenant.getId(), request.name().trim(), email,
                passwordEncoder.encode(request.password()), Role.TENANT_ADMIN);
        user.setLastLoginAt(Instant.now(clock));
        users.save(user);
        audit.record(tenant.getId(), user.getId(), "TENANT_REGISTERED", "tenant", tenant.getId(), null, ip);
        return openSession(user, tenant);
    }

    @Transactional
    public Session login(LoginRequest request, String ip) {
        SignIn signIn = authenticate(request, ip, "LOGIN");
        return openSession(signIn.user(), signIn.tenant());
    }

    /** Usuário e empresa de um login bem-sucedido. */
    public record SignIn(User user, Tenant tenant) {
    }

    /**
     * Confere e-mail e senha com os mesmos limites e auditoria do login do painel, sem abrir sessão.
     * Usado também pela extensão do navegador.
     */
    @Transactional
    public SignIn authenticate(LoginRequest request, String ip, String auditAction) {
        String email = User.normalizeEmail(request.email());
        rateLimiter.check("login-ip", ip, 20, Duration.ofMinutes(5));
        rateLimiter.check("login-email", email, 8, Duration.ofMinutes(15));

        User user = users.findByEmail(email).orElse(null);
        boolean passwordOk = passwordEncoder.matches(request.password(),
                user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !passwordOk) {
            if (user != null) {
                audit.record(user.getTenantId(), user.getId(), "LOGIN_FAILED", "user", user.getId(), null, ip);
            }
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "invalid-credentials", "E-mail ou senha inválidos.");
        }
        Tenant tenant = assertCanSignIn(user);
        user.setLastLoginAt(Instant.now(clock));
        audit.record(user.getTenantId(), user.getId(), auditAction, "user", user.getId(), null, ip);
        return new SignIn(user, tenant);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public Session refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "session-expired", "Sua sessão expirou. Entre novamente.");
        }
        IssuedToken rotated = refreshTokens.rotate(rawRefreshToken);
        User user = users.findById(rotated.userId())
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "session-expired",
                        "Sua sessão expirou. Entre novamente."));
        Tenant tenant = assertCanSignIn(user);
        return new Session(tokenService.issueAccessToken(user), rotated, MeResponse.of(user, tenant));
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokens.revokeFamilyOf(rawRefreshToken);
        }
    }

    /** Sempre "sucesso" para o cliente, exista ou não o e-mail (evita enumeração de contas). */
    @Transactional
    public void forgotPassword(String rawEmail, String ip) {
        String email = User.normalizeEmail(rawEmail);
        rateLimiter.check("forgot-ip", ip, 10, Duration.ofHours(1));
        rateLimiter.check("forgot-email", email, 3, Duration.ofHours(1));

        users.findByEmail(email).filter(User::isActive).ifPresent(user -> {
            Instant now = Instant.now(clock);
            resetTokens.invalidateAllForUser(user.getId(), now);
            String raw = Tokens.random();
            resetTokens.save(new PasswordResetToken(user.getId(), Tokens.sha256Hex(raw), now.plus(RESET_TOKEN_TTL)));
            audit.record(user.getTenantId(), user.getId(), "PASSWORD_RESET_REQUESTED", "user", user.getId(), null, ip);
            mailService.send(user.getEmail(), "Redefinição de senha — Grupromo", """
                    Olá, %s.

                    Recebemos um pedido para redefinir a senha da sua conta no Grupromo.
                    Para criar uma nova senha, acesse o link abaixo (válido por 1 hora):

                    %s/redefinir-senha?token=%s

                    Se você não fez este pedido, ignore este e-mail: sua senha continua a mesma.
                    """.formatted(user.getName(), publicUrl, raw));
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword, String ip) {
        rateLimiter.check("reset-ip", ip, 20, Duration.ofHours(1));
        Instant now = Instant.now(clock);
        PasswordResetToken token = resetTokens.findByTokenHashForUpdate(Tokens.sha256Hex(rawToken))
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST, "invalid-reset-token",
                        "Este link de redefinição é inválido ou expirou. Solicite um novo."));
        User user = users.findById(token.getUserId()).orElseThrow();
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        token.markUsed(now);
        refreshTokens.revokeAllForUser(user.getId(), null);
        extensionSessions.revokeAllForUser(user.getId(), now);
        audit.record(user.getTenantId(), user.getId(), "PASSWORD_RESET", "user", user.getId(), null, ip);
    }

    /** Troca a senha do usuário autenticado e encerra as demais sessões (mantém a atual). */
    @Transactional
    public void changePassword(UUID userId, String currentPassword, String newPassword, String currentRefreshToken) {
        rateLimiter.check("change-password", userId.toString(), 10, Duration.ofMinutes(15));
        User user = users.findById(userId).orElseThrow();
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "wrong-password", "A senha atual está incorreta.");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        UUID keep = refreshTokens.familyOf(currentRefreshToken).orElse(null);
        refreshTokens.revokeAllForUser(user.getId(), keep);
        extensionSessions.revokeAllForUser(user.getId(), Instant.now(clock));
        audit.record(user.getTenantId(), user.getId(), "PASSWORD_CHANGED", "user", user.getId(), Map.of());
    }

    private Session openSession(User user, Tenant tenant) {
        return new Session(tokenService.issueAccessToken(user), refreshTokens.issue(user.getId()),
                MeResponse.of(user, tenant));
    }

    /** Lança 403 se o usuário ou a empresa estiverem desativados. */
    public Tenant assertCanSignIn(User user) {
        if (!user.isActive()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "user-disabled",
                    "Seu acesso foi desativado. Fale com o administrador da sua conta.");
        }
        if (user.getTenantId() == null) {
            return null;
        }
        Tenant tenant = tenants.findById(user.getTenantId()).orElseThrow();
        if (!tenant.isActive()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "tenant-suspended",
                    "Esta conta está suspensa. Entre em contato com o suporte.");
        }
        return tenant;
    }
}
