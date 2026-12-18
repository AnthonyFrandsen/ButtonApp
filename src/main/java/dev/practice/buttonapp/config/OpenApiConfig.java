package dev.practice.buttonapp.config;

import dev.practice.buttonapp.security.JwtAuthFilter;
import dev.practice.buttonapp.web.ErrorResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI metadata: bearer scheme, Problem Details responses and the X-Renewed-Token response header. */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";
    static final String PROBLEM_REF = "#/components/schemas/ProblemDetail";

    @Bean
    OpenAPI openApi() {
        Schema<?> problem = new ObjectSchema()
            .description("RFC 9457 Problem Details")
            .addProperty("type", new StringSchema().example("about:blank"))
            .addProperty("title", new StringSchema())
            .addProperty("status", new IntegerSchema())
            .addProperty("detail", new StringSchema())
            .addProperty("instance", new StringSchema());
        return new OpenAPI()
            .info(new Info()
                .title("Spring Boot Security Practice API")
                .version("v1")
                .description("Stateless JWT authentication, three-tier authorization and a shared button. "
                    + "Authenticated responses may carry a fresh token in the X-Renewed-Token header."
                )
            ).components(new Components()
                .addSecuritySchemes(
                    BEARER,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                )
                .addSchemas("ProblemDetail", problem)
            ).addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    OperationCustomizer problemAndHeaderCustomizer() {
        return (operation, handlerMethod) -> {
            boolean isPublic = handlerMethod.hasMethodAnnotation(SecurityRequirements.class);

            Set<Integer> codes = new LinkedHashSet<>();
            ErrorResponses declared = handlerMethod.getMethodAnnotation(ErrorResponses.class);
            if (declared != null) {
                for (int c : declared.value()) {
                    codes.add(c);
                }
            }
            if (!isPublic) {
                codes.add(401);
                codes.add(403);
            }

            ApiResponses responses = operation.getResponses();
            if (responses == null) {
                responses = new ApiResponses();
                operation.setResponses(responses);
            }
            for (int code : codes) {
                String key = String.valueOf(code);
                if (!responses.containsKey(key)) {
                    responses.addApiResponse(key, problemResponse(code));
                }
            }
            if (!isPublic) {
                Header renewed = new Header()
                    .description("A fresh 15-minute token, present when the request's token had under 5 minutes "
                        + "left. Sent regardless of the response status. The token used for the request is "
                        + "superseded, so use this one from now on.")
                    .schema(new StringSchema());
                responses.values().forEach(r -> r.addHeaderObject(JwtAuthFilter.RENEWED_HEADER, renewed));
            }
            return operation;
        };
    }

    private static ApiResponse problemResponse(int code) {
        ApiResponse response = new ApiResponse().description(describe(code));
        Schema<Object> ref = new Schema<>();
        ref.set$ref(PROBLEM_REF);
        response.content(new Content().addMediaType("application/problem+json", new MediaType().schema(ref)));
        if (code == 429 || code == 503) {
            response.addHeaderObject(
                "Retry-After",
                new Header().description("Seconds to wait before retrying").schema(new IntegerSchema())
            );
        }
        return response;
    }

    private static String describe(int code) {
        return switch (code) {
            case 400 -> "Invalid input";
            case 401 -> "Missing, invalid, expired or superseded token (or failed login)";
            case 403 -> "Forbidden, or the account is frozen";
            case 404 -> "Not found";
            case 409 -> "Conflict";
            case 429 -> "Cooldown active";
            case 503 -> "Button store unavailable";
            default -> "Error";
        };
    }
}
