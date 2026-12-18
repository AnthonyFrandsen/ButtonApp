package dev.practice.buttonapp.web;

import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.AuditLog;
import dev.practice.buttonapp.service.MaintenanceMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Superadmin-only switch for maintenance mode; access is enforced by a route rule in {@code SecurityConfig}. */
@RestController
@RequestMapping("/api/v1/admin/maintenance")
@Tag(name = "Admin")
public class MaintenanceController {

    public record MaintenanceState(boolean enabled) {}

    private final MaintenanceMode maintenance;
    private final AuditLog audit;

    public MaintenanceController(MaintenanceMode maintenance, AuditLog audit) {
        this.maintenance = maintenance;
        this.audit = audit;
    }

    @GetMapping
    @Operation(summary = "View maintenance mode", description = "Superadmin only.")
    public MaintenanceState get() {
        return new MaintenanceState(maintenance.isEnabled());
    }

    @PutMapping
    @Operation(
            summary = "Turn maintenance mode on or off",
            description = "Superadmin only. While on, every /api/v1 request except login answers 503 with "
                    + "Retry-After, unless the caller is a Superadmin. Returns the new state.")
    public MaintenanceState set(
            @RequestBody MaintenanceState request,
            @Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        maintenance.set(request.enabled());
        audit.record("maintenance_toggled", principal.id(), principal.username(), null, null,
                "enabled=" + request.enabled());
        return new MaintenanceState(maintenance.isEnabled());
    }
}
