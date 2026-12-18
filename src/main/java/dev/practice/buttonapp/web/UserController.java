package dev.practice.buttonapp.web;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.AccountService;
import dev.practice.buttonapp.service.Paging;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
public class UserController {

    public record UserView(long id, String username, Role role, AccountStatus status, long score) {}

    public record RoleRequest(Role role) {}

    public record ResetPasswordRequest(String newPassword) {}

    private final AccountService accounts;

    public UserController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    @ErrorResponses({400})
    @Operation(
            summary = "List accounts",
            description = "Active accounts by default, sorted by username ascending. "
                    + "Pass status=FROZEN to find frozen accounts (for example, to unfreeze them).")
    public PageResponse<UserView> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "ACTIVE") AccountStatus status) {
        Paging paging = Paging.of(page, size);
        var items = accounts.listUsers(status, paging).stream().map(UserController::view).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), accounts.countUsers(status));
    }

    @PostMapping("/{id}/freeze")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({404, 409})
    @Operation(summary = "Freeze an account", description = "Only accounts in a lower tier than the caller.")
    public void freeze(
            @PathVariable long id, @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        accounts.freeze(principal, id);
    }

    @PostMapping("/{id}/unfreeze")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({404, 409})
    @Operation(summary = "Unfreeze an account", description = "Only accounts in a lower tier than the caller.")
    public void unfreeze(
            @PathVariable long id, @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        accounts.unfreeze(principal, id);
    }

    @PutMapping("/{id}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({400, 404, 409})
    @Operation(
            summary = "Change a non-superadmin's role",
            description = "Superadmin only. Moves exactly one tier: USER to ADMIN, ADMIN to SUPERADMIN, or ADMIN to USER.")
    public void changeRole(
            @PathVariable long id,
            @RequestBody RoleRequest request,
            @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        accounts.changeRole(principal, id, request.role());
    }

    @PutMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ErrorResponses({400, 404, 503})
    @Operation(
            summary = "Set a non-superadmin's password",
            description = "Superadmin only. No current password needed. Forces the target to log in again.")
    public void resetPassword(
            @PathVariable long id,
            @RequestBody ResetPasswordRequest request,
            @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        accounts.resetPassword(principal, id, request.newPassword());
    }

    private static UserView view(AccountRepository.UserRow r) {
        return new UserView(r.id(), r.username(), r.role(), r.status(), r.score());
    }
}
