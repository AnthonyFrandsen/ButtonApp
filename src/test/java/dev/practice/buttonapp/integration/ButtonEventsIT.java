package dev.practice.buttonapp.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.event.ButtonPressedEvent;
import dev.practice.buttonapp.service.ButtonService;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * {@link RecordApplicationEvents} makes the test framework record every event published in the application context
 * during each test method; {@link ApplicationEvents} gives access to them.
 */
@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
class ButtonEventsIT extends IntegrationTestBase {

    private static final String PRESS = "/api/v1/button/press";

    @Autowired ApplicationEvents events;

    @Test
    void acceptedPressPublishesExactlyOneEventAndARejectedPressNone() throws Exception {
        long id = createAccount("Event User", Role.USER);
        String token = tokenFor(id);

        post(PRESS, token, null).andExpect(status().isOk());
        post(PRESS, token, null).andExpect(status().isTooManyRequests()); // cooldown: no event

        assertThat(events.stream(ButtonPressedEvent.class)).singleElement().satisfies(e -> {
            assertThat(e.accountId()).isEqualTo(id);
            assertThat(e.username()).isEqualTo("Event User");
            assertThat(e.awarded()).isEqualTo(ButtonService.ButtonType.STANDARD);
            assertThat(e.points()).isEqualTo(1);
            assertThat(e.score()).isEqualTo(1);
        });
    }

    @Test
    void listenerLogsThePressOnAnAsyncExecutorThread(CapturedOutput output) throws Exception {
        String token = tokenFor(createAccount("Async User", Role.USER));
        post(PRESS, token, null).andExpect(status().isOk());

        // The listener runs on another thread, so poll the captured log instead of sleeping a fixed time.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getOut())
                .containsPattern("Button pressed: accountId=\\d+ user=\"Async User\" .* thread=async-\\d+"));
    }
}
