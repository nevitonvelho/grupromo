package com.grupix.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.util.AntPathMatcher;

/**
 * Autorização das rotas autenticadas: tokens do painel acessam tudo (com @PreAuthorize por papel);
 * tokens da extensão do navegador ({@code scp=extension}) só acessam o que a extensão usa.
 */
public final class ExtensionScope implements AuthorizationManager<RequestAuthorizationContext> {

    private record Route(HttpMethod method, String pattern) {
    }

    /**
     * Ler o próprio perfil, ofertas, imagens e campanhas; criar ofertas e imagens; conferir preços;
     * consultar um produto na loja conectada (link de afiliado), sem ver as credenciais;
     * enviar o login do Mercado Livre (só administradores; nunca é devolvido);
     * incluir oferta em campanha.
     */
    static final List<Route> ALLOWED = List.of(
            new Route(HttpMethod.GET, "/api/v1/me"),
            new Route(HttpMethod.GET, "/api/v1/offers"),
            new Route(HttpMethod.GET, "/api/v1/offers/categories"),
            new Route(HttpMethod.POST, "/api/v1/offers"),
            new Route(HttpMethod.GET, "/api/v1/offers/by-source"),
            new Route(HttpMethod.GET, "/api/v1/offers/price-check"),
            new Route(HttpMethod.POST, "/api/v1/offers/*/price"),
            new Route(HttpMethod.GET, "/api/v1/integrations/*/products"),
            new Route(HttpMethod.PUT, "/api/v1/integrations/MERCADO_LIVRE"),
            new Route(HttpMethod.POST, "/api/v1/media"),
            new Route(HttpMethod.GET, "/api/v1/media/*"),
            new Route(HttpMethod.GET, "/api/v1/campaigns"),
            new Route(HttpMethod.POST, "/api/v1/campaigns/*/offers"));

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication auth = authentication.get();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return new AuthorizationDecision(false);
        }
        if (auth instanceof JwtAuthenticationToken jwt
                && TokenService.SCOPE_EXTENSION.equals(jwt.getToken().getClaimAsString(JwtConfig.CLAIM_SCOPE))) {
            return new AuthorizationDecision(allowed(context.getRequest()));
        }
        return new AuthorizationDecision(true);
    }

    static boolean allowed(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return ALLOWED.stream().anyMatch(r -> r.method().matches(request.getMethod()) && MATCHER.match(r.pattern(), path));
    }
}
