package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class TokenIT extends IntegrationTestBase {

    private static final String ME = "/api/v1/me";

    @Test
    void missingAndMalformedTokensAreUnauthorized() throws Exception {
        get(ME, null)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        get(ME, "not-a-jwt").andExpect(status().isUnauthorized());
        String valid = tokenFor(rootId);
        get(ME, valid.substring(0, valid.length() - 3) + "abc").andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIsUnauthorized() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = jwt.issue(id, 0, Duration.ofSeconds(1));
        Thread.sleep(2100);
        get(ME, token).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithWrongVersionIsUnauthorized() throws Exception {
        long id = createAccount("Real User", Role.USER);
        get(ME, jwt.issue(id, 7)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenFarFromExpiryIsNotRenewed() throws Exception {
        long id = createAccount("Real User", Role.USER);
        get(ME, tokenFor(id)).andExpect(status().isOk()).andExpect(header().doesNotExist("X-Renewed-Token"));
        assertThat(accounts.findById(id).orElseThrow().tokenVersion()).isZero();
    }

    @Test
    void tokenInsideRenewalWindowIsSlidingRenewedAndSuperseded() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String old = jwt.issue(id, 0, Duration.ofMinutes(2));

        String renewed = get(ME, old)
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Renewed-Token"))
                .andReturn()
                .getResponse()
                .getHeader("X-Renewed-Token");

        assertThat(accounts.findById(id).orElseThrow().tokenVersion()).isEqualTo(1);
        assertThat(redis.opsForHash().get("acct:" + id, "tv")).isEqualTo("1");

        get(ME, old).andExpect(status().isUnauthorized());
        get(ME, renewed).andExpect(status().isOk()).andExpect(header().doesNotExist("X-Renewed-Token"));
    }

    @Test
    void renewedHeaderIsSentEvenWhenTheResponseIsAnError() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String old = jwt.issue(id, 0, Duration.ofMinutes(2));
        get("/api/v1/registrations", old)
                .andExpect(status().isForbidden())
                .andExpect(header().exists("X-Renewed-Token"));
    }

    @Test
    void exactlyOneOfManyConcurrentRenewalsSucceeds() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = jwt.issue(id, 0, Duration.ofMinutes(2));
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return get(ME, token).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        int ok = 0;
        int unauthorized = 0;
        for (Future<Integer> f : results) {
            int s = f.get();
            if (s == 200) {
                ok++;
            } else if (s == 401) {
                unauthorized++;
            }
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(unauthorized).isEqualTo(threads - 1);
        assertThat(accounts.findById(id).orElseThrow().tokenVersion()).isEqualTo(1);
    }

    @Test
    void frozenAccountGetsForbiddenAndIsNotRenewed() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = jwt.issue(id, 0, Duration.ofMinutes(2));
        accounts.updateStatus(id, AccountStatus.FROZEN);
        get(ME, token).andExpect(status().isForbidden()).andExpect(header().doesNotExist("X-Renewed-Token"));
        assertThat(accounts.findById(id).orElseThrow().tokenVersion()).isZero();
    }

    @Test
    void roleAndStatusAreReadFromTheDatabaseOnEveryRequest() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = tokenFor(id);
        get("/api/v1/registrations", token).andExpect(status().isForbidden());
        accounts.updateRole(id, Role.ADMIN);
        get("/api/v1/registrations", token).andExpect(status().isOk());
        accounts.updateStatus(id, AccountStatus.FROZEN);
        get("/api/v1/registrations", token).andExpect(status().isForbidden());
    }

    @Test
    void cacheIsRepairedFromPostgresAndSupersededTokensAreRejected() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String first = tokenFor(id);
        get(ME, first).andExpect(status().isOk()); // warms Redis with version 0
        long bumped = accounts.updatePasswordAndBumpVersion(id, encoder.encode(PASSWORD));
        // PostgreSQL moved on but Redis was not told: the cache says 0, the DB says 1. A token for the DB
        // version is not in the cache, so the slow path must accept it and repair the cache.
        String second = jwt.issue(id, bumped);
        get(ME, second).andExpect(status().isOk());
        assertThat(redis.opsForHash().get("acct:" + id, "tv")).isEqualTo(String.valueOf(bumped));
        // The superseded token no longer matches.
        get(ME, first).andExpect(status().isUnauthorized());
    }

    @Test
    void lastActiveIsTrackedAndFlushed() throws Exception {
        long id = createAccount("Real User", Role.USER);
        get(ME, tokenFor(id)).andExpect(status().isOk());
        flusher.flush();
        assertThat(accounts.findById(id).orElseThrow().lastActive()).isNotNull();
    }
}
