package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class AdminIT extends IntegrationTestBase {

    // ---- freeze / unfreeze ------------------------------------------------------------------

    @Test
    void adminFreezesAndUnfreezesUsersOnly() throws Exception {
        long admin = createAccount("Anna Admin", Role.ADMIN);
        long otherAdmin = createAccount("Adam Admin", Role.ADMIN);
        long user = createAccount("Real User", Role.USER);
        String adminToken = tokenFor(admin);

        post("/api/v1/users/" + user + "/freeze", adminToken, null).andExpect(status().isNoContent());
        assertThat(accounts.findById(user).orElseThrow().status()).isEqualTo(AccountStatus.FROZEN);
        post("/api/v1/users/" + user + "/freeze", adminToken, null).andExpect(status().isConflict());
        get("/api/v1/me", tokenFor(user)).andExpect(status().isForbidden());

        post("/api/v1/users/" + user + "/unfreeze", adminToken, null).andExpect(status().isNoContent());
        post("/api/v1/users/" + user + "/unfreeze", adminToken, null).andExpect(status().isConflict());
        get("/api/v1/me", tokenFor(user)).andExpect(status().isOk());

        post("/api/v1/users/" + otherAdmin + "/freeze", adminToken, null).andExpect(status().isForbidden());
        post("/api/v1/users/" + admin + "/freeze", adminToken, null).andExpect(status().isForbidden());
        post("/api/v1/users/" + rootId + "/freeze", adminToken, null).andExpect(status().isForbidden());
        post("/api/v1/users/9999/freeze", adminToken, null).andExpect(status().isNotFound());
    }

    @Test
    void superadminFreezesAdminsButNotSuperadminsOrThemselves() throws Exception {
        long admin = createAccount("Anna Admin", Role.ADMIN);
        long otherRoot = createAccount("Second Root", Role.SUPERADMIN);
        post("/api/v1/users/" + admin + "/freeze", rootToken(), null).andExpect(status().isNoContent());
        post("/api/v1/users/" + admin + "/unfreeze", rootToken(), null).andExpect(status().isNoContent());
        post("/api/v1/users/" + otherRoot + "/freeze", rootToken(), null).andExpect(status().isForbidden());
        post("/api/v1/users/" + rootId + "/freeze", rootToken(), null).andExpect(status().isForbidden());
    }

    @Test
    void ordinaryUsersCannotAdminister() throws Exception {
        long user = createAccount("Real User", Role.USER);
        long victim = createAccount("Other User", Role.USER);
        String token = tokenFor(user);
        post("/api/v1/users/" + victim + "/freeze", token, null).andExpect(status().isForbidden());
        get("/api/v1/users", token).andExpect(status().isForbidden());
        post("/api/v1/me/demote", token, null).andExpect(status().isForbidden());
        put("/api/v1/users/" + victim + "/role", token, json("role", "ADMIN")).andExpect(status().isForbidden());
        put("/api/v1/users/" + victim + "/password", token, json("newPassword", "a brand new password"))
                .andExpect(status().isForbidden());
    }

    // ---- user listing -----------------------------------------------------------------------

    @Test
    void userListIsPaginatedSortedAndExcludesFrozenAccounts() throws Exception {
        long admin = createAccount("Anna Admin", Role.ADMIN);
        createAccount("Charlie", Role.USER);
        createAccount("bravo", Role.USER);
        long frozen = createAccount("Zed Frozen", Role.USER);
        accounts.updateStatus(frozen, AccountStatus.FROZEN);
        String token = tokenFor(admin);

        // Active: Anna Admin, bravo, Charlie, Root Admin (case-insensitive order)
        get("/api/v1/users", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.items[0].username").value("Anna Admin"))
                .andExpect(jsonPath("$.items[1].username").value("bravo"))
                .andExpect(jsonPath("$.items[2].username").value("Charlie"))
                .andExpect(jsonPath("$.items[3].username").value("Root Admin"));

        get("/api/v1/users?page=2&size=3", token)
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("Root Admin"));

        get("/api/v1/users?status=FROZEN", token)
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].username").value("Zed Frozen"));
    }

    @Test
    void invalidPagingIs400() throws Exception {
        String token = rootToken();
        for (String q : new String[] {"page=0", "page=-1", "size=0", "size=501", "page=abc", "status=NOPE"}) {
            get("/api/v1/users?" + q, token).andExpect(status().isBadRequest());
        }
        get("/api/v1/users?size=500", token).andExpect(status().isOk());
    }

    // ---- roles ------------------------------------------------------------------------------

    @Test
    void superadminPromotesAndDemotesOneTierAtATime() throws Exception {
        long user = createAccount("Real User", Role.USER);
        String userToken = tokenFor(user);
        String url = "/api/v1/users/" + user + "/role";

        put(url, rootToken(), json("role", "SUPERADMIN")).andExpect(status().isBadRequest()); // skips a tier
        put(url, rootToken(), json("role", "USER")).andExpect(status().isConflict()); // no change
        put(url, rootToken(), "{}").andExpect(status().isBadRequest());
        put(url, rootToken(), json("role", "WIZARD")).andExpect(status().isBadRequest());

        get("/api/v1/registrations", userToken).andExpect(status().isForbidden());
        put(url, rootToken(), json("role", "ADMIN")).andExpect(status().isNoContent());
        // Role changes do not touch the token version, and take effect on the next request.
        assertThat(accounts.findById(user).orElseThrow().tokenVersion()).isZero();
        get("/api/v1/registrations", userToken).andExpect(status().isOk());

        put(url, rootToken(), json("role", "SUPERADMIN")).andExpect(status().isNoContent());
        // Another Superadmin's role cannot be changed.
        put(url, rootToken(), json("role", "ADMIN")).andExpect(status().isForbidden());
        // Nor your own through this endpoint.
        put("/api/v1/users/" + rootId + "/role", rootToken(), json("role", "ADMIN")).andExpect(status().isForbidden());
        put("/api/v1/users/9999/role", rootToken(), json("role", "ADMIN")).andExpect(status().isNotFound());
    }

    @Test
    void adminCannotChangeRoles() throws Exception {
        long admin = createAccount("Anna Admin", Role.ADMIN);
        long user = createAccount("Real User", Role.USER);
        put("/api/v1/users/" + user + "/role", tokenFor(admin), json("role", "ADMIN"))
                .andExpect(status().isForbidden());
    }

    // ---- self-demotion ----------------------------------------------------------------------

    @Test
    void adminDemotesSelfToUser() throws Exception {
        long admin = createAccount("Anna Admin", Role.ADMIN);
        String token = tokenFor(admin);
        post("/api/v1/me/demote", token, null).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("USER"));
        get("/api/v1/registrations", token).andExpect(status().isForbidden());
        post("/api/v1/me/demote", token, null).andExpect(status().isForbidden());
    }

    @Test
    void lastSuperadminCannotDemoteThemselves() throws Exception {
        post("/api/v1/me/demote", rootToken(), null).andExpect(status().isConflict());
        assertThat(accounts.findById(rootId).orElseThrow().role()).isEqualTo(Role.SUPERADMIN);
    }

    @Test
    void superadminDemotesSelfWhenAnotherExists() throws Exception {
        createAccount("Second Root", Role.SUPERADMIN);
        post("/api/v1/me/demote", rootToken(), null).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void frozenOrMissingOtherSuperadminDoesNotCount() throws Exception {
        long other = createAccount("Second Root", Role.SUPERADMIN);
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", other); // not reachable via the API
        post("/api/v1/me/demote", rootToken(), null).andExpect(status().isConflict());
    }

    @Test
    void simultaneousSelfDemotionsNeverLeaveZeroSuperadmins() throws Exception {
        long second = createAccount("Second Root", Role.SUPERADMIN);
        for (int round = 0; round < 5; round++) {
            jdbc.update("UPDATE accounts SET role = 'SUPERADMIN' WHERE id IN (?, ?)", rootId, second);
            String t1 = tokenFor(rootId);
            String t2 = tokenFor(second);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (String t : new String[] {t1, t2}) {
                results.add(pool.submit(() -> {
                    start.await();
                    return post("/api/v1/me/demote", t, null).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            pool.shutdown();

            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts WHERE role = 'SUPERADMIN'", Long.class))
                    .isEqualTo(1L);
        }
    }

    // ---- passwords --------------------------------------------------------------------------

    @Test
    void superadminResetsAFrozenUsersPasswordAndForcesRelogin() throws Exception {
        long user = createAccount("Real User", Role.USER);
        String oldToken = tokenFor(user);
        accounts.updateStatus(user, AccountStatus.FROZEN);

        put("/api/v1/users/" + user + "/password", rootToken(), json("newPassword", "a brand new password"))
                .andExpect(status().isNoContent());

        assertThat(accounts.findById(user).orElseThrow().tokenVersion()).isEqualTo(1);
        get("/api/v1/me", oldToken).andExpect(status().isUnauthorized());

        accounts.updateStatus(user, AccountStatus.ACTIVE);
        post("/api/v1/auth/login", null, json("username", "Real User", "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", null, json("username", "Real User", "password", "a brand new password"))
                .andExpect(status().isOk());
    }

    @Test
    void resetRulesAreEnforced() throws Exception {
        long otherRoot = createAccount("Second Root", Role.SUPERADMIN);
        long user = createAccount("Real User", Role.USER);
        put("/api/v1/users/" + otherRoot + "/password", rootToken(), json("newPassword", "a brand new password"))
                .andExpect(status().isForbidden());
        put("/api/v1/users/" + rootId + "/password", rootToken(), json("newPassword", "a brand new password"))
                .andExpect(status().isForbidden());
        put("/api/v1/users/9999/password", rootToken(), json("newPassword", "a brand new password"))
                .andExpect(status().isNotFound());
        put("/api/v1/users/" + user + "/password", rootToken(), json("newPassword", "short"))
                .andExpect(status().isBadRequest());
        long admin = createAccount("Anna Admin", Role.ADMIN);
        put("/api/v1/users/" + user + "/password", tokenFor(admin), json("newPassword", "a brand new password"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownPasswordChangeRequiresTheCurrentPasswordAndInvalidatesTokens() throws Exception {
        long user = createAccount("Real User", Role.USER);
        String token = tokenFor(user);
        String url = "/api/v1/me/password";

        put(url, token, json("currentPassword", "wrong password 123", "newPassword", "another long password"))
                .andExpect(status().isBadRequest());
        put(url, token, json("currentPassword", PASSWORD, "newPassword", "short")).andExpect(status().isBadRequest());
        put(url, token, json("newPassword", "another long password")).andExpect(status().isBadRequest());

        put(url, token, json("currentPassword", PASSWORD, "newPassword", "another long password"))
                .andExpect(status().isNoContent());
        get("/api/v1/me", token).andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", null, json("username", "Real User", "password", "another long password"))
                .andExpect(status().isOk());
    }

    @Test
    void passwordChangeInsideTheRenewalWindowDoesNotBumpTheVersionTwice() throws Exception {
        long user = createAccount("Real User", Role.USER);
        String nearExpiry = jwt.issue(user, 0, java.time.Duration.ofMinutes(2));
        put("/api/v1/me/password", nearExpiry, json("currentPassword", PASSWORD, "newPassword", "another long password"))
                .andExpect(status().isNoContent());
        assertThat(accounts.findById(user).orElseThrow().tokenVersion()).isEqualTo(1);
    }

    @Test
    void auditLogsNeverNeedPasswordsOrTokens() throws Exception {
        // Smoke test: every audited action completes without error.
        long user = createAccount("Real User", Role.USER);
        String id = read(post("/api/v1/auth/register", null, json("username", "New Person", "password", PASSWORD)), "$.id");
        post("/api/v1/registrations/" + id + "/approve", rootToken(), null).andExpect(status().isOk());
        post("/api/v1/users/" + user + "/freeze", rootToken(), null).andExpect(status().isNoContent());
        post("/api/v1/users/" + user + "/unfreeze", rootToken(), null).andExpect(status().isNoContent());
        put("/api/v1/users/" + user + "/role", rootToken(), json("role", "ADMIN")).andExpect(status().isNoContent());
        put("/api/v1/users/" + user + "/password", rootToken(), json("newPassword", "a brand new password"))
                .andExpect(status().isNoContent());
    }
}
