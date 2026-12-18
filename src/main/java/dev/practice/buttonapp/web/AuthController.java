package dev.practice.buttonapp.web;

import dev.practice.buttonapp.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
public class AuthController {

    public record RegisterRequest(String username, String password) {}

    public record RegisterResponse(long id, String username, String status) {}

    public record LoginRequest(String username, String password) {}

    public record LoginResponse(String token, String tokenType, long expiresInSeconds) {}

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @SecurityRequirements
    @ErrorResponses({400, 409})
    @Operation(summary = "Submit an account request", description = "Creates a pending registration request.")
    public RegisterResponse register(@RequestBody RegisterRequest request) {
        AuthService.Registered r = auth.register(request.username(), request.password());
        return new RegisterResponse(r.id(), r.username(), "PENDING");
    }

    @PostMapping("/login")
    @SecurityRequirements
    @ErrorResponses({401})
    @Operation(summary = "Get a token", description = "Returns a 15-minute bearer token. Failures return one generic 401 message.")
    public LoginResponse login(@RequestBody LoginRequest request) {
        AuthService.LoginResult r = auth.login(request.username(), request.password());
        return new LoginResponse(r.token(), "Bearer", r.expiresInSeconds());
    }
}
