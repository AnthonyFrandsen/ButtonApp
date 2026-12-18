package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.practice.buttonapp.event.ButtonPressLogger;
import dev.practice.buttonapp.event.ButtonPressedEvent;
import dev.practice.buttonapp.service.ButtonService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Without a Spring context there is no proxy, so the "@Async" method simply runs on the calling thread. */
@ExtendWith(OutputCaptureExtension.class)
class ButtonPressLoggerTest {

    @Test
    void logsThePressAndTheCurrentThread(CapturedOutput output) {
        var event = new ButtonPressedEvent(
                7, "Pat", ButtonService.ButtonType.PERFECT, 50, 51, Instant.parse("2026-01-02T03:04:05Z"));
        new ButtonPressLogger().onButtonPressed(event);

        assertThat(output).contains(
                "Button pressed: accountId=7 user=\"Pat\" awarded=PERFECT points=50 score=51 at=2026-01-02T03:04:05Z",
                "thread=" + Thread.currentThread().getName());
    }
}
