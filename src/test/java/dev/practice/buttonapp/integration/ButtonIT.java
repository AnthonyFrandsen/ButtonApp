package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.practice.buttonapp.domain.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ButtonIT extends IntegrationTestBase {

    private static final String BUTTON = "/api/v1/button";
    private static final String PRESS = "/api/v1/button/press";

    private String user(String name) {
        return tokenFor(createAccount(name, Role.USER));
    }

    @Test
    void buttonStartsStandardAndViewingDoesNotChangeIt() throws Exception {
        String token = user("Real User");
        for (int i = 0; i < 3; i++) {
            get(BUTTON, token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value("STANDARD"))
                    .andExpect(jsonPath("$.points").value(1));
        }
    }

    @Test
    void buttonEndpointsRequireAuthentication() throws Exception {
        get(BUTTON, null).andExpect(status().isUnauthorized());
        post(PRESS, null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void standardPressAwardsOnePoint() throws Exception {
        String token = user("Real User");
        post(PRESS, token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.awarded").value("STANDARD"))
                .andExpect(jsonPath("$.points").value(1))
                .andExpect(jsonPath("$.score").value(1));
        get("/api/v1/me", token).andExpect(jsonPath("$.score").value(1));
    }

    @Test
    void perfectPressAwardsFiftyThenTheButtonReRolls() throws Exception {
        String token = user("Real User");
        setButtonPerfect(true);
        roller.next = false;
        get(BUTTON, token).andExpect(jsonPath("$.type").value("PERFECT")).andExpect(jsonPath("$.points").value(50));
        post(PRESS, token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.awarded").value("PERFECT"))
                .andExpect(jsonPath("$.points").value(50))
                .andExpect(jsonPath("$.score").value(50));
        get(BUTTON, token).andExpect(jsonPath("$.type").value("STANDARD"));
    }

    @Test
    void reRollCanMakeTheNextButtonPerfect() throws Exception {
        String token = user("Real User");
        roller.next = true;
        post(PRESS, token, null).andExpect(jsonPath("$.awarded").value("STANDARD"));
        get(BUTTON, token).andExpect(jsonPath("$.type").value("PERFECT"));
    }

    @Test
    void pressDuringCooldownIsRejectedWithoutScoringReRollingOrRestartingTheCooldown() throws Exception {
        String token = user("Real User");
        roller.next = true;
        post(PRESS, token, null).andExpect(status().isOk()); // button is now perfect
        roller.next = false;

        post(PRESS, token, null)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429));

        // Not re-rolled: still perfect. Not scored: still 1 point.
        get(BUTTON, token).andExpect(jsonPath("$.type").value("PERFECT"));
        get("/api/v1/me", token).andExpect(jsonPath("$.score").value(1));

        // The cooldown ran from the accepted press, so waiting it out is enough.
        Thread.sleep(1700);
        post(PRESS, token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.awarded").value("PERFECT"))
                .andExpect(jsonPath("$.score").value(51));
    }

    @Test
    void perfectButtonIsAwardedExactlyOnceUnderConcurrentPresses() throws Exception {
        int users = 20;
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            tokens.add(user("Racer " + (char) ('A' + i)));
        }
        setButtonPerfect(true);
        roller.next = false;

        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (String token : tokens) {
            results.add(pool.submit(() -> {
                start.await();
                return post(PRESS, token, null).andReturn().getResponse().getContentAsString();
            }));
        }
        start.countDown();
        int perfect = 0;
        long points = 0;
        for (Future<String> f : results) {
            String body = f.get();
            if ("PERFECT".equals(JsonPath.read(body, "$.awarded"))) {
                perfect++;
            }
            points += ((Number) JsonPath.read(body, "$.points")).longValue();
        }
        pool.shutdown();
        assertThat(perfect).isEqualTo(1);
        assertThat(points).isEqualTo(50 + (users - 1));
    }

    @Test
    void sameUserPressingConcurrentlyIsAcceptedOnce() throws Exception {
        String token = user("Real User");
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return post(PRESS, token, null).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        int accepted = 0;
        int rejected = 0;
        for (Future<Integer> f : results) {
            int s = f.get();
            if (s == 200) {
                accepted++;
            } else if (s == 429) {
                rejected++;
            }
        }
        pool.shutdown();
        assertThat(accepted).isEqualTo(1);
        assertThat(rejected).isEqualTo(threads - 1);
    }

    @Test
    void buttonEndpointsAnswer503WhenRedisIsDownButAuthStillFallsBackToPostgres() throws Exception {
        String token = user("Real User");
        get(BUTTON, token).andExpect(status().isOk()); // warm
        var docker = REDIS.getDockerClient();
        docker.pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            get(BUTTON, token).andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "5"));
            post(PRESS, token, null).andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After"));
            get(BUTTON, null).andExpect(status().isUnauthorized());
            get(BUTTON, "garbage").andExpect(status().isUnauthorized());
            // Authentication and non-button endpoints keep working from PostgreSQL.
            get("/api/v1/me", token).andExpect(status().isOk());
            // Password changes live entirely in PostgreSQL and still work; the old token is superseded.
            put("/api/v1/me/password", token, json("currentPassword", PASSWORD, "newPassword", "another long password"))
                    .andExpect(status().isNoContent());
            get("/api/v1/me", token).andExpect(status().isUnauthorized());
        } finally {
            docker.unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
        Thread.sleep(500); // let the Redis client settle after the pause
        post("/api/v1/auth/login", null, json("username", "Real User", "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", null, json("username", "Real User", "password", "another long password"))
                .andExpect(status().isOk());
    }
}
