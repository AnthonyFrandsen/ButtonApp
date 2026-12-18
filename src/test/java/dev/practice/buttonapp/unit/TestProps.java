package dev.practice.buttonapp.unit;

import dev.practice.buttonapp.config.AppProperties;
import java.time.Duration;

final class TestProps {

    static final String SECRET = "unit-test-secret-unit-test-secret-1234";

    private TestProps() {}

    static AppProperties props() {
        return props(SECRET);
    }

    static AppProperties props(String secret) {
        return new AppProperties(
                new AppProperties.Jwt(secret, Duration.ofMinutes(15), Duration.ofMinutes(5)),
                new AppProperties.Superadmin("Root Admin", "root password 12345"),
                new AppProperties.Button(Duration.ofSeconds(3), 1, 50, 1),
                new AppProperties.Cache(Duration.ofSeconds(10), Duration.ofHours(1), Duration.ofSeconds(10)),
                new AppProperties.Report(Duration.ofSeconds(60)),
                new AppProperties.Security(4),
                Duration.ofSeconds(5));
    }
}
