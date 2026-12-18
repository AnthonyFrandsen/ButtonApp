package dev.practice.buttonapp.security;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.AuthRow;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.store.RedisStore;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates bearer tokens.
 *
 * <ul>
 *   <li>Fast path: token outside the renewal window and its version matches Redis. Only role and status are
 *       read from PostgreSQL.
 *   <li>Slow path: PostgreSQL decides. A superseded token is rejected; inside the renewal window the version
 *       is advanced with an optimistic lock and a fresh token is returned in {@code X-Renewed-Token}.
 * </ul>
 *
 * A request that cannot be authenticated simply continues anonymously, so protected endpoints answer 401
 * through the entry point while public endpoints are unaffected by a stale token.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    public static final String RENEWED_HEADER = "X-Renewed-Token";
    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwtService jwt;
    private final AccountRepository accounts;
    private final RedisStore store;
    private final TransactionTemplate tx;
    private final AppProperties props;

    public JwtAuthFilter(
        JwtService jwt,
        AccountRepository accounts,
        RedisStore store,
        TransactionTemplate tx,
        AppProperties props
    ) {
        this.jwt = jwt;
        this.accounts = accounts;
        this.store = store;
        this.tx = tx;
        this.props = props;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            Optional<JwtService.Claims> claims = jwt.parse(header.substring(7).trim());
            claims.ifPresent(value -> authenticate(value, req, res).ifPresent(principal -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities()));
                SecurityContextHolder.setContext(ctx);
            }));
        }
        chain.doFilter(req, res);
    }

    private Optional<AuthPrincipal> authenticate(JwtService.Claims c, HttpServletRequest req, HttpServletResponse res) {
        long id = c.accountId();
        boolean nearExpiry = Duration.between(Instant.now(), c.expiresAt()).compareTo(props.jwt().renewWindow()) < 0;

        Optional<Long> cached = Optional.empty();
        boolean redisUp = true;
        try {
            cached = store.getTokenVersion(id);
        } catch (StoreUnavailableException e) {
            redisUp = false;
        }

        boolean fastPath = !nearExpiry && cached.isPresent() && cached.get() == c.tokenVersion();

        Optional<AuthRow> found = accounts.findAuthRow(id);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AuthRow row = found.get();

        if (!fastPath) {
            if (row.tokenVersion() != c.tokenVersion()) {
                if (redisUp) {
                    bestEffort(() -> store.setTokenVersion(id, row.tokenVersion()));
                }
                return Optional.empty();
            }
            if (redisUp && (cached.isEmpty() || cached.get() != row.tokenVersion())) {
                bestEffort(() -> store.setTokenVersion(id, row.tokenVersion()));
            }
        }

        AuthPrincipal principal = new AuthPrincipal(row.id(), row.username(), row.role(), row.status());
        if (row.status() == AccountStatus.FROZEN) {
            return Optional.of(principal);
        }

        if (nearExpiry && !isPasswordChange(req)) {
            Long renewed;
            try {
                renewed = tx.execute(status -> {
                    Optional<Long> next = accounts.incrementTokenVersionIfEquals(id, c.tokenVersion());
                    if (next.isEmpty()) {
                        return null;
                    }
                    // A Redis failure here rolls the increment back, so PostgreSQL and Redis never disagree.
                    store.setTokenVersion(id, next.get());
                    return next.get();
                });
            } catch (StoreUnavailableException e) {
                renewed = -1L; // renewal skipped; the current token is still valid
            }
            if (renewed == null) {
                return Optional.empty(); // lost the race to another request carrying the same token
            }
            if (renewed >= 0) {
                res.setHeader(RENEWED_HEADER, jwt.issue(id, renewed));
            }
        }

        if (redisUp) {
            bestEffort(() -> store.touch(id));
        }
        return Optional.of(principal);
    }

    private static boolean isPasswordChange(HttpServletRequest req) {
        return "PUT".equals(req.getMethod()) && req.getRequestURI().endsWith("/api/v1/me/password");
    }

    private static void bestEffort(Runnable r) {
        try {
            r.run();
        } catch (StoreUnavailableException e) {
            log.debug("Redis unavailable; continuing with PostgreSQL only");
        }
    }
}
