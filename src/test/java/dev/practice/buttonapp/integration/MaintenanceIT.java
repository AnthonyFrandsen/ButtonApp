package dev.practice.buttonapp.integration;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.service.MaintenanceMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MaintenanceIT extends IntegrationTestBase {

    private static final String URL = "/api/v1/admin/maintenance";

    @Autowired MaintenanceMode maintenance;

    /** The Spring context (and so this singleton flag) is shared by every IT class: never leave it on. */
    @AfterEach
    void turnMaintenanceOff() {
        maintenance.set(false);
    }

    @Test
    void offByDefaultAndApiWorksNormally() throws Exception {
        long user = createAccount("Plain User", Role.USER);
        get("/api/v1/button", tokenFor(user)).andExpect(status().isOk());
        get(URL, rootToken()).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void whenOnUsersAndAdminsGet503ProblemWithRetryAfter() throws Exception {
        long user = createAccount("Plain User", Role.USER);
        long admin = createAccount("Plain Admin", Role.ADMIN);
        put(URL, rootToken(), "{\"enabled\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        for (long id : new long[] {user, admin}) {
            get("/api/v1/button", tokenFor(id))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(header().string("Retry-After", "5"))
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.title").value("Service Unavailable"));
        }
        // Rejected before authorization, so an anonymous caller also sees 503 rather than 401.
        get("/api/v1/me", null).andExpect(status().isServiceUnavailable());
    }

    @Test
    void whenOnLoginAndNonApiPathsStillWork() throws Exception {
        createAccount("Plain User", Role.USER);
        maintenance.set(true);
        post("/api/v1/auth/login", null, json("username", "Plain User", "password", PASSWORD))
                .andExpect(status().isOk());
        get("/v3/api-docs", null).andExpect(status().isOk());
    }

    @Test
    void whenOnSuperadminGetsThroughAndCanTurnItOff() throws Exception {
        long user = createAccount("Plain User", Role.USER);
        maintenance.set(true);
        get("/api/v1/button", rootToken()).andExpect(status().isOk());
        get(URL, rootToken()).andExpect(jsonPath("$.enabled").value(true));

        put(URL, rootToken(), "{\"enabled\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
        get("/api/v1/button", tokenFor(user)).andExpect(status().isOk());
    }

    @Test
    void frozenSuperadminIsNotExempt() throws Exception {
        long other = createAccount("Second Root", Role.SUPERADMIN);
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", other);
        maintenance.set(true);
        get("/api/v1/me", tokenFor(other)).andExpect(status().isServiceUnavailable());
    }

    @Test
    void toggleIsSuperadminOnly() throws Exception {
        long user = createAccount("Plain User", Role.USER);
        long admin = createAccount("Plain Admin", Role.ADMIN);
        for (long id : new long[] {user, admin}) {
            get(URL, tokenFor(id)).andExpect(status().isForbidden());
            put(URL, tokenFor(id), "{\"enabled\":true}").andExpect(status().isForbidden());
        }
        get(URL, null).andExpect(status().isUnauthorized());
        put(URL, null, "{\"enabled\":true}").andExpect(status().isUnauthorized());
        get(URL, rootToken()).andExpect(jsonPath("$.enabled").value(false));
    }
}
