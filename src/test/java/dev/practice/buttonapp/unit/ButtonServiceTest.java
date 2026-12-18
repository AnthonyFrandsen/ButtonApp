package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.event.ButtonPressedEvent;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.repository.ButtonStateRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.ButtonService;
import dev.practice.buttonapp.store.RedisStore;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

class ButtonServiceTest {

    private final RedisStore store = mock(RedisStore.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final ButtonStateRepository buttonState = mock(ButtonStateRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ButtonService service =
            new ButtonService(store, accounts, buttonState, () -> true, TestProps.props(), events);
    private final AuthPrincipal principal = new AuthPrincipal(5, "Pat", Role.USER, AccountStatus.ACTIVE);

    private static RedisStore.PressOutcome ok(long points, long score, boolean perfect) {
        return new RedisStore.PressOutcome(RedisStore.PressKind.OK, points, score, perfect, true, 0);
    }

    private static RedisStore.PressOutcome kind(RedisStore.PressKind k, long retryMs) {
        return new RedisStore.PressOutcome(k, 0, 0, false, false, retryMs);
    }

    @Test
    void viewReadsRedisWhenPresent() {
        when(store.getButtonPerfect()).thenReturn(Optional.of(true));
        assertThat(service.view()).isEqualTo(new ButtonService.View(ButtonService.ButtonType.PERFECT, 50));
        when(store.getButtonPerfect()).thenReturn(Optional.of(false));
        assertThat(service.view()).isEqualTo(new ButtonService.View(ButtonService.ButtonType.STANDARD, 1));
    }

    @Test
    void viewLoadsFromPostgresWhenRedisIsEmpty() {
        when(store.getButtonPerfect()).thenReturn(Optional.empty());
        when(buttonState.isPerfect()).thenReturn(true);
        assertThat(service.view().type()).isEqualTo(ButtonService.ButtonType.PERFECT);
        verify(store).loadButton(true);
    }

    @Test
    void acceptedPressReportsTheAwardedType() {
        when(store.press(anyLong(), anyBoolean())).thenReturn(ok(50, 51, true));
        var result = service.press(principal);
        assertThat(result.awarded()).isEqualTo(ButtonService.ButtonType.PERFECT);
        assertThat(result.points()).isEqualTo(50);
        assertThat(result.score()).isEqualTo(51);
        verify(store).press(5, true); // the roller above always answers true
    }

    @Test
    void acceptedPressPublishesAnEventDescribingIt() {
        when(store.press(anyLong(), anyBoolean())).thenReturn(ok(50, 51, true));
        Instant before = Instant.now();
        service.press(principal);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOfSatisfying(ButtonPressedEvent.class, e -> {
            assertThat(e.accountId()).isEqualTo(5);
            assertThat(e.username()).isEqualTo("Pat");
            assertThat(e.awarded()).isEqualTo(ButtonService.ButtonType.PERFECT);
            assertThat(e.points()).isEqualTo(50);
            assertThat(e.score()).isEqualTo(51);
            assertThat(e.at()).isBetween(before, Instant.now());
        });
    }

    @Test
    void rejectedPressesPublishNothing() {
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.COOLDOWN, 500));
        assertThatThrownBy(() -> service.press(principal)).isInstanceOf(ApiException.class);

        when(accounts.findById(5)).thenReturn(Optional.empty());
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.NEEDS_LOAD, 0));
        assertThatThrownBy(() -> service.press(principal)).isInstanceOf(ApiException.class);

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void cooldownBecomesA429WithRoundedUpRetryAfter() {
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.COOLDOWN, 1200));
        assertThatThrownBy(() -> service.press(principal))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(e.retryAfterSeconds()).isEqualTo(2L);
                });
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.COOLDOWN, 0));
        assertThatThrownBy(() -> service.press(principal))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.retryAfterSeconds()).isEqualTo(1L));
    }

    @Test
    void missingCacheEntryIsLoadedFromPostgresAndRetried() {
        Account account = new Account(5, "Pat", "h", Role.USER, AccountStatus.ACTIVE, 0, 3, null, null, null, null);
        when(accounts.findById(5)).thenReturn(Optional.of(account));
        when(buttonState.isPerfect()).thenReturn(false);
        when(store.press(anyLong(), anyBoolean()))
                .thenReturn(kind(RedisStore.PressKind.NEEDS_LOAD, 0))
                .thenReturn(ok(1, 4, false));
        assertThat(service.press(principal).score()).isEqualTo(4);
        verify(store).load(account);
        verify(store).loadButton(false);
    }

    @Test
    void stillMissingAfterLoadingIs503() {
        Account account = new Account(5, "Pat", "h", Role.USER, AccountStatus.ACTIVE, 0, 3, null, null, null, null);
        when(accounts.findById(5)).thenReturn(Optional.of(account));
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.NEEDS_LOAD, 0));
        assertThatThrownBy(() -> service.press(principal))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.retryAfterSeconds()).isEqualTo(5L);
                });
    }

    @Test
    void unknownAccountDuringLoadIs401() {
        when(accounts.findById(5)).thenReturn(Optional.empty());
        when(store.press(anyLong(), anyBoolean())).thenReturn(kind(RedisStore.PressKind.NEEDS_LOAD, 0));
        assertThatThrownBy(() -> service.press(principal))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
