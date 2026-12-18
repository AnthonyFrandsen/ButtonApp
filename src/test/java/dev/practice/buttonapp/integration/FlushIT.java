package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;

class FlushIT extends IntegrationTestBase {

    private static final String PRESS = "/api/v1/button/press";

    @Test
    void pressesAreWrittenToPostgresOnFlush() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = tokenFor(id);
        post(PRESS, token, null).andExpect(status().isOk());

        assertThat(accounts.findById(id).orElseThrow().score()).isZero(); // not flushed yet
        assertThat(redis.opsForSet().size("dirty")).isPositive();
        assertThat(redis.getExpire("acct:" + id)).isEqualTo(-1L); // dirty entries are never evictable

        int written = flusher.flush();
        assertThat(written).isPositive();

        Account a = accounts.findById(id).orElseThrow();
        assertThat(a.score()).isEqualTo(1);
        assertThat(a.lastPress()).isNotNull();
        assertThat(a.lastActive()).isNotNull();
        assertThat(redis.opsForSet().size("dirty")).isZero();
        assertThat(redis.getExpire("acct:" + id)).isPositive(); // clean entries can be evicted
        assertThat(flusher.flush()).isZero();
    }

    @Test
    void buttonStateIsFlushed() throws Exception {
        String token = tokenFor(createAccount("Real User", Role.USER));
        roller.next = true;
        post(PRESS, token, null).andExpect(status().isOk());
        flusher.flush();
        assertThat(jdbc.queryForObject("SELECT perfect FROM button_state WHERE id = 1", Boolean.class)).isTrue();
    }

    @Test
    void flushNeverLowersAStoredScore() throws Exception {
        long id = createAccount("Real User", Role.USER);
        post(PRESS, tokenFor(id), null).andExpect(status().isOk());
        jdbc.update("UPDATE accounts SET score = 100 WHERE id = ?", id);
        flusher.flush();
        assertThat(accounts.findById(id).orElseThrow().score()).isEqualTo(100);
    }

    @Test
    void emptyRedisIsRebuiltFromPostgresIncludingTheCooldown() throws Exception {
        long id = createAccount("Real User", Role.USER);
        String token = tokenFor(id);
        post(PRESS, token, null).andExpect(status().isOk());
        flusher.flush();

        redis.execute((RedisCallback<Object>) c -> {
            c.serverCommands().flushAll();
            return null;
        });

        // The flushed last_press still enforces the cooldown after Redis lost everything.
        post(PRESS, token, null).andExpect(status().isTooManyRequests());
        Thread.sleep(1700);
        post(PRESS, token, null).andExpect(status().isOk()).andExpect(jsonPath("$.score").value(2));
    }

    @Test
    void entriesWithoutAnyCachedFieldsAreDroppedFromTheDirtySet() throws Exception {
        redis.opsForSet().add("dirty", "424242");
        flusher.flush();
        assertThat(redis.opsForSet().size("dirty")).isZero();
    }
}
