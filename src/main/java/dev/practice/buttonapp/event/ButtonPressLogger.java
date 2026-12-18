package dev.practice.buttonapp.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Logs every accepted button press, off the request thread.
 *
 * <p>{@link EventListener} subscribes the method to {@link ButtonPressedEvent}s; {@link Async} (enabled by
 * {@code @EnableAsync} in {@code AppConfig}) makes Spring hand each call to the auto-configured
 * {@code applicationTaskExecutor}, whose threads are named {@code async-N}. The publisher returns as soon as the task
 * is queued, so a slow listener never delays the HTTP response, and an exception here never fails the press.
 *
 * <p>Two things to know:
 * <ul>
 *   <li>{@code @Async} works through the Spring proxy around this bean. Calling the method from inside the same
 *       class ({@code this.onButtonPressed(...)}) bypasses the proxy and runs synchronously.</li>
 *   <li>This is a plain {@code @EventListener}, not a {@code @TransactionalEventListener}: the press runs as one
 *       Redis script, not inside a database transaction, so there is no commit to wait for. The service publishes
 *       only after the script has accepted the press.</li>
 * </ul>
 */
@Component
public class ButtonPressLogger {

    private static final Logger log = LoggerFactory.getLogger(ButtonPressLogger.class);

    @Async
    @EventListener
    public void onButtonPressed(ButtonPressedEvent event) {
        log.info("Button pressed: accountId={} user=\"{}\" awarded={} points={} score={} at={} thread={}",
                event.accountId(), event.username(), event.awarded(), event.points(), event.score(), event.at(),
                Thread.currentThread().getName());
    }
}
