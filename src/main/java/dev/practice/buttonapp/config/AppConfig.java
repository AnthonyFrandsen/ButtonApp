package dev.practice.buttonapp.config;

import dev.practice.buttonapp.service.PerfectRoller;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * {@code @EnableAsync} turns on {@code @Async} method proxies. No executor is declared here on purpose: Spring Boot
 * auto-configures {@code applicationTaskExecutor} (a thread pool tuned by {@code spring.task.execution.*}) and
 * {@code @Async} uses it by default.
 */
@Configuration
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class AppConfig {

    @Bean
    PasswordEncoder passwordEncoder(AppProperties props) {
        return new BCryptPasswordEncoder(props.security().bcryptStrength());
    }

    /** Random source for the button re-roll. Replace this bean in tests for deterministic outcomes. */
    @Bean
    PerfectRoller perfectRoller(AppProperties props) {
        int chance = props.button().perfectChancePercent();
        return () -> ThreadLocalRandom.current().nextInt(100) < chance;
    }
}
