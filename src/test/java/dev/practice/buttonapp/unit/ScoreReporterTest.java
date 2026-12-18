package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.repository.AccountRepository.UserRow;
import dev.practice.buttonapp.service.ScoreReporter;
import dev.practice.buttonapp.service.ScoreReporter.Entry;
import dev.practice.buttonapp.store.RedisStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ScoreReporterTest {

    private static final int PAGE = 500; // ScoreReporter.PAGE_SIZE

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final RedisStore store = mock(RedisStore.class);
    private final ScoreReporter reporter = new ScoreReporter(accounts, store);

    private static UserRow row(long id, String name, long score) {
        return new UserRow(id, name, Role.USER, AccountStatus.ACTIVE, score);
    }

    private void activePlayers(UserRow... rows) {
        when(accounts.listByStatus(AccountStatus.ACTIVE, PAGE, 0)).thenReturn(List.of(rows));
    }

    @Test
    void redisScoreOverridesTheFlushedPostgresScore() {
        activePlayers(row(1, "Alice", 5), row(2, "Bob", 7));
        when(store.getScore(1)).thenReturn(Optional.of(40L));
        when(store.getScore(2)).thenReturn(Optional.of(9L));

        assertThat(reporter.report()).containsExactly(
                new Entry(1, "Alice", 40, true),
                new Entry(2, "Bob", 9, true));
    }

    @Test
    void postgresScoreIsUsedOnARedisMiss() {
        activePlayers(row(1, "Alice", 5), row(2, "Bob", 7));
        when(store.getScore(1)).thenReturn(Optional.of(6L));
        when(store.getScore(2)).thenReturn(Optional.empty());

        assertThat(reporter.report()).containsExactly(
                new Entry(2, "Bob", 7, false),
                new Entry(1, "Alice", 6, true));
    }

    @Test
    void fallsBackToPostgresAndStopsAskingRedisWhenItIsDown() {
        activePlayers(row(1, "Alice", 5), row(2, "Bob", 7), row(3, "Carol", 1));
        when(store.getScore(anyLong())).thenThrow(new StoreUnavailableException(new RuntimeException("down")));

        assertThat(reporter.report()).containsExactly(
                new Entry(2, "Bob", 7, false),
                new Entry(1, "Alice", 5, false),
                new Entry(3, "Carol", 1, false));
        verify(store, times(1)).getScore(anyLong()); // one failure, one warning; no timeout per player
    }

    @Test
    void walksEveryPageOfActivePlayers() {
        List<UserRow> first = new ArrayList<>();
        for (int i = 0; i < PAGE; i++) {
            first.add(row(i + 1, "Player " + i, i));
        }
        when(accounts.listByStatus(AccountStatus.ACTIVE, PAGE, 0)).thenReturn(first);
        when(accounts.listByStatus(AccountStatus.ACTIVE, PAGE, PAGE)).thenReturn(List.of(row(9999, "Last", 1000)));
        when(store.getScore(anyLong())).thenReturn(Optional.empty());

        List<Entry> report = reporter.report();

        assertThat(report).hasSize(PAGE + 1);
        assertThat(report.getFirst()).isEqualTo(new Entry(9999, "Last", 1000, false));
        assertThat(report.getLast().score()).isZero();
        verify(accounts, times(2)).listByStatus(eq(AccountStatus.ACTIVE), anyInt(), anyLong());
    }

    @Test
    void equalScoresAreOrderedByUsernameIgnoringCase() {
        activePlayers(row(1, "bob", 3), row(2, "Alice", 3));
        when(store.getScore(anyLong())).thenReturn(Optional.empty());

        assertThat(reporter.report()).extracting(Entry::username).containsExactly("Alice", "bob");
    }

    @Test
    void noActivePlayersGivesAnEmptyReport() {
        activePlayers();
        assertThat(reporter.report()).isEmpty();
    }

    @Test
    void scheduledRunSwallowsFailuresSoTheSchedulerKeepsGoing() {
        when(accounts.listByStatus(eq(AccountStatus.ACTIVE), anyInt(), anyLong()))
                .thenThrow(new IllegalStateException("database down"));
        assertThatCode(reporter::scheduledReport).doesNotThrowAnyException();
    }
}
