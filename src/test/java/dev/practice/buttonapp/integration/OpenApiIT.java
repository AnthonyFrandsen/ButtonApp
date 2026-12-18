package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;

class OpenApiIT extends IntegrationTestBase {

    /** Every endpoint in the PRD's API surface, as {path, method}. */
    private static final List<String[]> ENDPOINTS = List.of(
            new String[] {"/api/v1/auth/register", "post"},
            new String[] {"/api/v1/auth/login", "post"},
            new String[] {"/api/v1/me", "get"},
            new String[] {"/api/v1/me/password", "put"},
            new String[] {"/api/v1/button", "get"},
            new String[] {"/api/v1/button/press", "post"},
            new String[] {"/api/v1/leaderboard", "get"},
            new String[] {"/api/v1/registrations", "get"},
            new String[] {"/api/v1/registrations/{id}/approve", "post"},
            new String[] {"/api/v1/registrations/{id}/reject", "post"},
            new String[] {"/api/v1/users", "get"},
            new String[] {"/api/v1/users/{id}/freeze", "post"},
            new String[] {"/api/v1/users/{id}/unfreeze", "post"},
            new String[] {"/api/v1/me/demote", "post"},
            new String[] {"/api/v1/users/{id}/role", "put"},
            new String[] {"/api/v1/users/{id}/password", "put"},
            new String[] {"/api/v1/admin/maintenance", "get"},
            new String[] {"/api/v1/admin/maintenance", "put"});

    @Test
    void docsArePublicAndCoverEveryEndpoint() throws Exception {
        var result = get("/v3/api-docs", null).andExpect(status().isOk());
        for (String[] e : ENDPOINTS) {
            result.andExpect(jsonPath("$.paths['" + e[0] + "']." + e[1]).exists());
        }
    }

    @Test
    void docsDescribeTheBearerSchemeProblemDetailsAndRenewedHeader() throws Exception {
        get("/v3/api-docs", null)
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail").exists())
                .andExpect(jsonPath("$.paths['/api/v1/me'].get.responses['200'].headers['X-Renewed-Token']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/me'].get.responses['401'].content['application/problem+json']")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/v1/button/press'].post.responses['429'].headers['Retry-After']")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/v1/button'].get.responses['503'].content['application/problem+json']")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post.responses['409']").exists());
    }

    @Test
    void publicEndpointsAreNotMarkedAsRequiringTheBearerToken() throws Exception {
        String body = get("/v3/api-docs", null).andReturn().getResponse().getContentAsString();
        Object security = com.jayway.jsonpath.JsonPath.read(body, "$.paths['/api/v1/auth/login'].post.security");
        assertThat((List<?>) security).isEmpty();
    }

    @Test
    void swaggerUiIsPublic() throws Exception {
        int page = get("/swagger-ui.html", null).andReturn().getResponse().getStatus();
        int index = get("/swagger-ui/index.html", null).andReturn().getResponse().getStatus();
        assertThat(page).isIn(200, 302);
        assertThat(index).isEqualTo(200);
    }
}
