package dev.practice.buttonapp.security;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.service.MaintenanceMode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects API requests with 503 while maintenance mode is on: a servlet filter that short-circuits the chain
 * (it writes the response and does not call {@code chain.doFilter}) when a condition holds.
 *
 * It is registered after {@link JwtAuthFilter}, so the {@code SecurityContext} is already populated and the
 * filter can let an authenticated Superadmin through, letting them keep using the API and switch maintenance
 * off again. Login stays open so a Superadmin can obtain a token. Paths outside {@code /api/v1/**} (Swagger UI,
 * the OpenAPI document, {@code /error}) are skipped entirely via {@link #shouldNotFilter}.
 */
public class MaintenanceFilter extends OncePerRequestFilter {

    private static final RequestMatcher API = PathPatternRequestMatcher.withDefaults().matcher("/api/v1/**");
    private static final RequestMatcher LOGIN =
        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/login");
    private static final String SUPERADMIN = "ROLE_SUPERADMIN";

    private final MaintenanceMode maintenance;
    private final AppProperties props;

    public MaintenanceFilter(MaintenanceMode maintenance, AppProperties props) {
        this.maintenance = maintenance;
        this.props = props;
    }

    /** {@link OncePerRequestFilter} hook: returning true skips {@link #doFilterInternal} for this request. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !API.matches(req) || LOGIN.matches(req);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (maintenance.isEnabled() && !isSuperadmin()) {
            long seconds = Math.max(1, props.unavailableRetryAfter().toSeconds());
            res.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
            ProblemResponses.write(res, 503, "Service Unavailable", "The API is down for maintenance");
            return;
        }
        chain.doFilter(req, res);
    }

    private static boolean isSuperadmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null
            && auth.isAuthenticated()
            && auth.getAuthorities().stream().anyMatch(a -> SUPERADMIN.equals(a.getAuthority()));
    }
}
