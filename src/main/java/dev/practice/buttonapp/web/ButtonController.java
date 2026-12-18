package dev.practice.buttonapp.web;

import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.ButtonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/button")
@Tag(name = "Button")
public class ButtonController {

    private final ButtonService button;

    public ButtonController(ButtonService button) {
        this.button = button;
    }

    @GetMapping
    @ErrorResponses({503})
    @Operation(summary = "View the button", description = "Shows the shared button's current type without affecting it.")
    public ButtonService.View view() {
        return button.view();
    }

    @PostMapping("/press")
    @ErrorResponses({429, 503})
    @Operation(
            summary = "Press the button",
            description = "Awards the type the button had when the press was accepted. 429 with Retry-After during the 3-second cooldown.")
    public ButtonService.PressResult press(@Parameter(hidden = true) @AuthenticationPrincipal AuthPrincipal principal) {
        return button.press(principal);
    }
}
