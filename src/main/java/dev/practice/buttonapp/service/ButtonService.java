package dev.practice.buttonapp.service;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.event.ButtonPressedEvent;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.repository.ButtonStateRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.store.RedisStore;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class ButtonService {

    public enum ButtonType { STANDARD, PERFECT }

    public record View(ButtonType type, int points) {}

    public record PressResult(ButtonType awarded, long points, long score) {}

    private final RedisStore store;
    private final AccountRepository accounts;
    private final ButtonStateRepository buttonState;
    private final PerfectRoller roller;
    private final AppProperties props;
    private final ApplicationEventPublisher events;

    /**
     * {@link ApplicationEventPublisher} is injected like any other bean (it is the application context itself).
     * Publishing an event decouples the press from whatever reacts to it: this service does not know who listens.
     */
    public ButtonService(
            RedisStore store,
            AccountRepository accounts,
            ButtonStateRepository buttonState,
            PerfectRoller roller,
            AppProperties props,
            ApplicationEventPublisher events) {
        this.store = store;
        this.accounts = accounts;
        this.buttonState = buttonState;
        this.roller = roller;
        this.props = props;
        this.events = events;
    }

    /** Redis failures surface as StoreUnavailableException, which the exception handler maps to 503. */
    public View view() {
        boolean perfect = store.getButtonPerfect().orElseGet(() -> {
            boolean fromDb = buttonState.isPerfect();
            store.loadButton(fromDb);
            return fromDb;
        });
        return view(perfect);
    }

    private View view(boolean perfect) {
        return perfect
                ? new View(ButtonType.PERFECT, props.button().perfectPoints())
                : new View(ButtonType.STANDARD, props.button().standardPoints());
    }

    public PressResult press(AuthPrincipal principal) {
        // The next button type is rolled up front so the whole press can run as one atomic Redis script.
        // A rejected press discards the roll and leaves the button untouched.
        boolean nextPerfect = roller.roll();
        RedisStore.PressOutcome outcome = store.press(principal.id(), nextPerfect);

        if (outcome.kind() == RedisStore.PressKind.NEEDS_LOAD) {
            Account account = accounts.findById(principal.id())
                    .orElseThrow(() -> ApiException.unauthorized("Authentication required"));
            store.load(account);
            store.loadButton(buttonState.isPerfect());
            outcome = store.press(principal.id(), nextPerfect);
            if (outcome.kind() == RedisStore.PressKind.NEEDS_LOAD) {
                throw ApiException.unavailable("Button store is not ready", props.unavailableRetryAfter().toSeconds());
            }
        }
        if (outcome.kind() == RedisStore.PressKind.COOLDOWN) {
            long seconds = Math.max(1, (outcome.retryAfterMs() + 999) / 1000);
            throw ApiException.tooManyRequests("Button is cooling down", seconds);
        }
        PressResult result = new PressResult(
                outcome.awardedPerfect() ? ButtonType.PERFECT : ButtonType.STANDARD, outcome.points(), outcome.score());
        // Only accepted presses get here: cooldown and store-unavailable paths have already thrown.
        // publishEvent calls synchronous listeners inline; @Async listeners just queue a task and return.
        events.publishEvent(new ButtonPressedEvent(
                principal.id(), principal.username(), result.awarded(), result.points(), result.score(), Instant.now()));
        return result;
    }
}
