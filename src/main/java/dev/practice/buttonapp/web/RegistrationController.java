package dev.practice.buttonapp.web;

import dev.practice.buttonapp.domain.RegistrationRequest;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.Paging;
import dev.practice.buttonapp.service.RegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/registrations")
@Tag(name = "Registrations")
public class RegistrationController {

    public record RegistrationView(long id, String username, String status, String createdAt) {}

    public record ApprovedResponse(long accountId) {}

    private final RegistrationService registrations;

    public RegistrationController(RegistrationService registrations) {
        this.registrations = registrations;
    }

    @GetMapping
    @ErrorResponses({400})
    @Operation(summary = "List pending registration requests", description = "Oldest first.")
    public List<RegistrationView> pending(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return registrations.listPending(Paging.of(page, size)).stream().map(RegistrationController::view).toList();
    }

    @PostMapping("/{id}/approve")
    @ErrorResponses({404, 409})
    @Operation(summary = "Approve a request", description = "Creates an active User account.")
    public ApprovedResponse approve(
            @PathVariable long id, @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        return new ApprovedResponse(registrations.approve(id, principal));
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({404, 409})
    @Operation(summary = "Reject a request", description = "Permanently blacklists the username, in any letter case.")
    public void reject(
            @PathVariable long id, @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        registrations.reject(id, principal);
    }

    private static RegistrationView view(RegistrationRequest r) {
        return new RegistrationView(r.id(), r.username(), r.status().name(), r.createdAt().toString());
    }
}
