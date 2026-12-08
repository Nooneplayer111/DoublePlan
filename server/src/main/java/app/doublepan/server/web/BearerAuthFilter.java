package app.doublepan.server.web;

import app.doublepan.server.auth.TokenService;
import app.doublepan.server.config.MysqlConfigured;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Conditional(MysqlConfigured.class)
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class BearerAuthFilter extends OncePerRequestFilter {

    private static final Set<String> OPEN = Set.of("/api/auth/register", "/api/auth/login");

    private final TokenService tokens;

    public BearerAuthFilter(TokenService tokens) {
        this.tokens = tokens;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || OPEN.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            unauthorized(response);
            return;
        }
        String token = header.substring("Bearer ".length()).trim();
        if (token.isEmpty()) {
            unauthorized(response);
            return;
        }
        var userId = tokens.authenticate(token);
        if (userId.isEmpty()) {
            unauthorized(response);
            return;
        }
        request.setAttribute(CurrentUser.USER_ID, userId.get());
        request.setAttribute(CurrentUser.TOKEN, token);
        chain.doFilter(request, response);
    }

    private static void unauthorized(HttpServletResponse response) throws IOException {
        HttpErrors.write(response, HttpStatus.UNAUTHORIZED.value(), "unauthorized", "Login is required.");
    }
}
