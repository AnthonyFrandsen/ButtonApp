package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AuthIT extends IntegrationTestBase {

    private static final String REGISTER = "/api/v1/auth/register";
    private static final String LOGIN = "/api/v1/auth/login";

    @Test
    void registrationCreatesPendingRequest() throws Exception {
        post(REGISTER, null, json("username", "Alice Smith", "password", PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.username").value("Alice Smith"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM registration_requests WHERE status = 'PENDING'", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void duplicateUsernameIsRejectedCaseInsensitively() throws Exception {
        post(REGISTER, null, json("username", "Alice Smith", "password", PASSWORD)).andExpect(status().isCreated());
        post(REGISTER, null, json("username", "ALICE smith", "password", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void usernameCollidingWithExistingAccountIsRejected() throws Exception {
        post(REGISTER, null, json("username", "root admin", "password", PASSWORD)).andExpect(status().isConflict());
    }

    @Test
    void visuallyIdenticalUnicodeNamesCollide() throws Exception {
        String composed = "José Garcia";
        String decomposed = "José Garcia";
        post(REGISTER, null, json("username", composed, "password", PASSWORD)).andExpect(status().isCreated());
        post(REGISTER, null, json("username", decomposed, "password", PASSWORD)).andExpect(status().isConflict());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "ab|not enough characters",
                "abcdefghijklmnopqrstuvwxyzabcdefg|too many characters",
                "' Bob'|too many spaces",
                "'Bob '|too many spaces",
                "'Bob  Smith'|too many spaces",
                "Bob123|invalid characters",
                "Bob_Smith|invalid characters"
            })
    void invalidUsernamesAreRejectedWithSpecificMessages(String username, String message) throws Exception {
        post(REGISTER, null, json("username", username, "password", PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString(message)));
    }

    @Test
    void invalidPasswordsAreRejected() throws Exception {
        post(REGISTER, null, json("username", "Dana Short", "password", "short"))
                .andExpect(status().isBadRequest());
        post(REGISTER, null, json("username", "Dana Short", "password", "x".repeat(65)))
                .andExpect(status().isBadRequest());
        // 40 characters but 80 UTF-8 bytes
        post(REGISTER, null, json("username", "Dana Short", "password", "é".repeat(40)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approvalCreatesAnActiveUserWhoCanLogIn() throws Exception {
        String id = read(post(REGISTER, null, json("username", "Alice Smith", "password", PASSWORD)), "$.id");

        get("/api/v1/registrations", rootToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("Alice Smith"));

        post("/api/v1/registrations/" + id + "/approve", rootToken(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").exists());
        post("/api/v1/registrations/" + id + "/approve", rootToken(), null).andExpect(status().isConflict());

        String token = read(post(LOGIN, null, json("username", "alice smith", "password", PASSWORD)), "$.token");
        get("/api/v1/me", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Alice Smith"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.score").value(0));
    }

    @Test
    void rejectedUsernameIsBlacklistedInEveryCase() throws Exception {
        String id = read(post(REGISTER, null, json("username", "Carol Jones", "password", PASSWORD)), "$.id");
        post("/api/v1/registrations/" + id + "/reject", rootToken(), null).andExpect(status().isNoContent());
        post("/api/v1/registrations/" + id + "/reject", rootToken(), null).andExpect(status().isConflict());

        post(REGISTER, null, json("username", "CAROL JONES", "password", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("previously rejected")));
    }

    @Test
    void unknownRegistrationIs404() throws Exception {
        post("/api/v1/registrations/999/approve", rootToken(), null).andExpect(status().isNotFound());
        post("/api/v1/registrations/999/reject", rootToken(), null).andExpect(status().isNotFound());
    }

    @Test
    void registrationEndpointsRequireAdmin() throws Exception {
        long userId = createAccount("Plain User", Role.USER);
        get("/api/v1/registrations", tokenFor(userId)).andExpect(status().isForbidden());
        get("/api/v1/registrations", null).andExpect(status().isUnauthorized());
    }

    @Test
    void everyLoginFailureLooksTheSame() throws Exception {
        long frozen = createAccount("Frozen Fran", Role.USER);
        accounts.updateStatus(frozen, AccountStatus.FROZEN);
        createAccount("Real User", Role.USER);

        String unknown = read(post(LOGIN, null, json("username", "Nobody Here", "password", PASSWORD))
                        .andExpect(status().isUnauthorized()), "$.detail");
        String wrong = read(post(LOGIN, null, json("username", "Real User", "password", "wrong password 1"))
                        .andExpect(status().isUnauthorized()), "$.detail");
        String frozenAcct = read(post(LOGIN, null, json("username", "Frozen Fran", "password", PASSWORD))
                        .andExpect(status().isUnauthorized()), "$.detail");
        assertThat(unknown).isEqualTo(wrong).isEqualTo(frozenAcct);

        post(LOGIN, null, "{}").andExpect(status().isUnauthorized());
        post(LOGIN, null, json("username", "Real User", "password", "x".repeat(100)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginRecordsLastLogin() throws Exception {
        long id = createAccount("Real User", Role.USER);
        post(LOGIN, null, json("username", "Real User", "password", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900));
        assertThat(accounts.findById(id).orElseThrow().lastLogin()).isNotNull();
    }

    @Test
    void staleTokenDoesNotBlockPublicEndpoints() throws Exception {
        post(LOGIN, "garbage.token.value", json("username", "Root Admin", "password", ROOT_PASSWORD))
                .andExpect(status().isOk());
    }
}
