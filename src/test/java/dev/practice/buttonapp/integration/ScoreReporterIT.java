package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.service.ScoreReporter;
import dev.practice.buttonapp.service.ScoreReporter.Entry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ScoreReporterIT extends IntegrationTestBase {

    @Autowired ScoreReporter reporter;

    @Test
    void reportsLiveRedisScoresBeforeTheyAreFlushedAndSkipsFrozenPlayers() throws Exception {
        long alice = createAccount("Alice", Role.USER);
        long frozen = createAccount("Zed Frozen", Role.USER);
        jdbc.update("UPDATE accounts SET score = 99 WHERE id = ?", frozen);
        accounts.updateStatus(frozen, AccountStatus.FROZEN);

        post("/api/v1/button/press", tokenFor(alice), null).andExpect(status().isOk());
        assertThat(accounts.findById(alice).orElseThrow().score()).isZero(); // not flushed yet

        assertThat(reporter.report()).containsExactly(
                new Entry(alice, "Alice", 1, true),
                new Entry(rootId, ROOT_NAME, 0, false));
    }
}
