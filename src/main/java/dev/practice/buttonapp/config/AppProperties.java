package dev.practice.buttonapp.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    Jwt jwt,
    Superadmin superadmin,
    Button button,
    Cache cache,
    Security security,
    Duration unavailableRetryAfter
) {
    public record Jwt(String secret, Duration ttl, Duration renewWindow) {}

    public record Superadmin(String username, String password) {}

    public record Button(Duration cooldown, int standardPoints, int perfectPoints, int perfectChancePercent) {}

    public record Cache(Duration flushInterval, Duration entryTtl, Duration activityGranularity) {}

    public record Security(int bcryptStrength) {}
}
