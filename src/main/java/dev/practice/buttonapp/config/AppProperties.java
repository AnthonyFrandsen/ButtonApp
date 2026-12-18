package dev.practice.buttonapp.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    Jwt jwt,
    Superadmin superadmin,
    Button button,
    Cache cache,
    Report report,
    Security security,
    Duration unavailableRetryAfter
) {
    public record Jwt(String secret, Duration ttl, Duration renewWindow) {}

    public record Superadmin(String username, String password) {}

    public record Button(Duration cooldown, int standardPoints, int perfectPoints, int perfectChancePercent) {}

    public record Cache(Duration flushInterval, Duration entryTtl, Duration activityGranularity) {}

    /** {@code scoreInterval} is read by {@code ScoreReporter}'s {@code @Scheduled} placeholder. */
    public record Report(Duration scoreInterval) {}

    public record Security(int bcryptStrength) {}
}
