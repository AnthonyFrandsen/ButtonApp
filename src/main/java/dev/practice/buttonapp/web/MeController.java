package dev.practice.buttonapp.web;

import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Me")
public class MeController {

    public record ChangePasswordRequest(String currentPassword, String newPassword) {}

    public record DemoteResponse(Role role) {}

    private final AccountService accounts;

    public MeController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    @Operation(summary = "View own account and score")
    public AccountService.Me me(@Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        return accounts.me(principal);
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({400, 503})
    @Operation(
            summary = "Change own password",
            description = "Requires the current password. Invalidates every token for the account, so log in again.")
    public void changePassword(
            @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody ChangePasswordRequest request) {
        accounts.changeOwnPassword(principal, request.currentPassword(), request.newPassword());
    }

    @PostMapping("/demote")
    @ErrorResponses({409})
    @Operation(
            summary = "Demote self one tier",
            description = "Admin to User, or Superadmin to Admin. The last active Superadmin is refused with 409.")
    public DemoteResponse demote(@Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        return new DemoteResponse(accounts.demoteSelf(principal));
    }
}
