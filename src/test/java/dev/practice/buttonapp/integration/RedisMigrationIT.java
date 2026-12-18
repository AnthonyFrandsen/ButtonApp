package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.migration.V2__DropRedisTokenVersion;
import dev.practice.buttonapp.store.RedisStore;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RedisMigrationIT extends IntegrationTestBase {

    @Autowired V2__DropRedisTokenVersion migration;
    @Autowired RedisStore store;

    @Test
    void migrationIsRecordedByFlyway() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '2' AND success", Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void removesOnlyTheTokenVersionField() {
        // More entries than one batch, so the batching path is exercised too.
        for (int i = 1; i <= 1_201; i++) {
            redis.opsForHash().putAll("acct:" + i, Map.of("tv", "3", "score", "7", "lp", "1", "la", "2"));
        }
        redis.opsForHash().put("acct:9999", "tv", "1"); // tv only: the hash disappears
        redis.opsForHash().put("other:1", "tv", "5"); // not an account entry

        assertThat(migration.dropTokenVersionFields()).isEqualTo(1_202);

        assertThat(redis.opsForHash().entries("acct:1")).containsOnlyKeys("score", "lp", "la");
        assertThat(redis.opsForHash().entries("acct:1201")).containsEntry("score", "7").doesNotContainKey("tv");
        assertThat(redis.hasKey("acct:9999")).isFalse();
        assertThat(redis.opsForHash().get("other:1", "tv")).isEqualTo("5");

        assertThat(migration.dropTokenVersionFields()).isZero(); // idempotent
    }

    @Test
    void anAuthenticatedRequestDropsAStaleTokenVersion() throws Exception {
        long id = createAccount("Real User", Role.USER);
        // Written by an older build; also inside the activity throttle, so touch skips its own write.
        redis.opsForHash().putAll("acct:" + id, Map.of("tv", "0", "la", String.valueOf(System.currentTimeMillis())));

        get("/api/v1/me", tokenFor(id)).andExpect(status().isOk());

        assertThat(redis.opsForHash().hasKey("acct:" + id, "tv")).isFalse();
    }

    @Test
    void loadingAnAccountDropsAStaleTokenVersion() {
        long id = createAccount("Real User", Role.USER);
        redis.opsForHash().put("acct:" + id, "tv", "0");

        store.load(accounts.findById(id).orElseThrow());

        assertThat(redis.opsForHash().hasKey("acct:" + id, "tv")).isFalse();
        assertThat(redis.opsForHash().hasKey("acct:" + id, "score")).isTrue();
    }
}
