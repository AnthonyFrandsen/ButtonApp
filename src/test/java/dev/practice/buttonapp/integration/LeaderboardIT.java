package dev.practice.buttonapp.integration;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import org.junit.jupiter.api.Test;

class LeaderboardIT extends IntegrationTestBase {

    private void score(long id, long score) {
        jdbc.update("UPDATE accounts SET score = ? WHERE id = ?", score, id);
    }

    @Test
    void sortedByScoreDescendingThenUsernameAscendingAndExcludesFrozen() throws Exception {
        long a = createAccount("Alice", Role.USER);
        long b = createAccount("bob", Role.USER);
        long c = createAccount("Carol", Role.USER);
        long frozen = createAccount("Zed Frozen", Role.USER);
        score(a, 10);
        score(b, 10);
        score(c, 30);
        score(frozen, 99);
        accounts.updateStatus(frozen, AccountStatus.FROZEN);
        String token = tokenFor(a);

        get("/api/v1/leaderboard", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4)) // Alice, bob, Carol, Root Admin
                .andExpect(jsonPath("$.items[0].username").value("Carol"))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[0].score").value(30))
                .andExpect(jsonPath("$.items[1].username").value("Alice"))
                .andExpect(jsonPath("$.items[2].username").value("bob"))
                .andExpect(jsonPath("$.items[3].username").value("Root Admin"))
                .andExpect(jsonPath("$.items[3].rank").value(4));
    }

    @Test
    void paginationUsesOneBasedPagesAndContinuesRanks() throws Exception {
        long a = createAccount("Alice", Role.USER);
        long b = createAccount("Bob", Role.USER);
        score(a, 5);
        score(b, 3);
        String token = tokenFor(a);

        get("/api/v1/leaderboard?page=2&size=2", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("Root Admin"))
                .andExpect(jsonPath("$.items[0].rank").value(3));
        get("/api/v1/leaderboard?page=3&size=2", token).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void invalidPagingIs400AndAuthIsRequired() throws Exception {
        String token = rootToken();
        get("/api/v1/leaderboard?page=0", token).andExpect(status().isBadRequest());
        get("/api/v1/leaderboard?size=501", token).andExpect(status().isBadRequest());
        get("/api/v1/leaderboard", null).andExpect(status().isUnauthorized());
    }

    @Test
    void scoresBecomeVisibleAfterAFlush() throws Exception {
        long a = createAccount("Alice", Role.USER);
        String token = tokenFor(a);
        post("/api/v1/button/press", token, null).andExpect(status().isOk());
        flusher.flush();
        get("/api/v1/leaderboard", token).andExpect(jsonPath("$.items[0].username").value("Alice"));
    }
}
