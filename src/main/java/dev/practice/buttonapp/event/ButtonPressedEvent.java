package dev.practice.buttonapp.event;

import dev.practice.buttonapp.service.ButtonService;
import java.time.Instant;

/**
 * Published through Spring's {@link org.springframework.context.ApplicationEventPublisher} after every accepted
 * button press. Since Spring 4.2 any object can be an application event, so a plain record is enough; there is no
 * need to extend {@code ApplicationEvent}. Listeners are matched by the event's type.
 */
public record ButtonPressedEvent(
        long accountId, String username, ButtonService.ButtonType awarded, long points, long score, Instant at) {}
