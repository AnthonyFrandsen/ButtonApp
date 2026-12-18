package dev.practice.buttonapp.integration;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

class ErrorHandlingIT extends IntegrationTestBase {

    @Test
    void unknownPathIs404ProblemDetails() throws Exception {
        get("/api/v1/nope", rootToken())
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unknownPathWithoutTokenIs401() throws Exception {
        get("/api/v1/nope", null).andExpect(status().isUnauthorized());
        get("/not-an-api-path", null).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongMethodIs405ProblemDetails() throws Exception {
        perform("DELETE", "/api/v1/button", rootToken(), null)
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void malformedJsonIs400ProblemDetails() throws Exception {
        post("/api/v1/auth/login", null, "{")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void nonNumericIdIs400() throws Exception {
        post("/api/v1/users/abc/freeze", rootToken(), null).andExpect(status().isBadRequest());
    }

    @Test
    void authenticationErrorsUseProblemDetails() throws Exception {
        get("/api/v1/me", "garbage")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(401));
        long user = createAccount("Real User", dev.practice.buttonapp.domain.Role.USER);
        get("/api/v1/users", tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(403));
    }
}
