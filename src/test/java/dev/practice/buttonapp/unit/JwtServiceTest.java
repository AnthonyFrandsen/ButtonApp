package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.practice.buttonapp.security.JwtService;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private final JwtService jwt = new JwtService(TestProps.props());

    @Test
    void roundTripCarriesOnlyIdAndVersion() {
        String token = jwt.issue(42, 7);
        var claims = jwt.parse(token).orElseThrow();
        assertThat(claims.accountId()).isEqualTo(42);
        assertThat(claims.tokenVersion()).isEqualTo(7);
        assertThat(claims.expiresAt()).isBetween(Instant.now().plus(Duration.ofMinutes(14)), Instant.now().plus(Duration.ofMinutes(16)));
    }

    @Test
    void customLifetimeIsHonoured() {
        var claims = jwt.parse(jwt.issue(1, 0, Duration.ofMinutes(2))).orElseThrow();
        assertThat(claims.expiresAt()).isBefore(Instant.now().plus(Duration.ofMinutes(3)));
    }

    @Test
    void garbageTamperedAndForeignTokensAreRejected() {
        assertThat(jwt.parse("garbage")).isEmpty();
        assertThat(jwt.parse("")).isEmpty();
        String token = jwt.issue(1, 0);
        assertThat(jwt.parse(token.substring(0, token.length() - 2) + "xx")).isEmpty();
        JwtService other = new JwtService(TestProps.props("a-completely-different-secret-value-123456"));
        assertThat(jwt.parse(other.issue(1, 0))).isEmpty();
    }

    @Test
    void expiredTokensAreRejectedWithoutClockSkew() throws Exception {
        String token = jwt.issue(1, 0, Duration.ofSeconds(1));
        assertThat(jwt.parse(token)).isPresent();
        Thread.sleep(2100);
        assertThat(jwt.parse(token)).isEmpty();
    }

    @Test
    void shortOrMissingSecretFailsFast() {
        assertThatThrownBy(() -> new JwtService(TestProps.props("too-short"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(TestProps.props(""))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(TestProps.props(null))).isInstanceOf(IllegalStateException.class);
    }
}
