package dev.practice.buttonapp.service;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.store.RedisStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically logs the current score of every active player, highest first.
 *
 * <p><b>Scheduling.</b> {@link Scheduled @Scheduled} (enabled by {@code @EnableScheduling} on {@code AppConfig})
 * makes Spring call {@link #scheduledReport()} on its task-scheduler thread, not on a request thread, so there is
 * no security context and no caller to return an error to: failures must be caught and logged here. Spring Boot's
 * default scheduler has a single thread shared with {@code CacheFlusher}, so a slow report delays the next flush.
 * {@code fixedRate} measures from the start of each run; {@code initialDelay} of one interval keeps it from firing
 * during startup.
 *
 * <p><b>Redis over PostgreSQL.</b> The player list comes from PostgreSQL (the source of truth for who is active),
 * but each score there can lag by up to one flush interval. The live score in Redis is preferred whenever it is
 * cached. If Redis is unreachable the report still runs on the flushed PostgreSQL scores, with one warning.
 */
@Component
public class ScoreReporter {

    private static final Logger log = LoggerFactory.getLogger(ScoreReporter.class);

    /** Rows fetched from PostgreSQL per query while walking all active players. */
    static final int PAGE_SIZE = 500;

    /** One line of the report. {@code live} is true when the score came from Redis, false for PostgreSQL. */
    public record Entry(long id, String username, long score, boolean live) {}

    private final AccountRepository accounts;
    private final RedisStore store;

    public ScoreReporter(AccountRepository accounts, RedisStore store) {
        this.accounts = accounts;
        this.store = store;
    }

    @Scheduled(fixedRateString = "${app.report.score-interval}", initialDelayString = "${app.report.score-interval}")
    public void scheduledReport() {
        try {
            report();
        } catch (RuntimeException e) {
            log.warn("Score report failed; will retry next cycle: {}", e.toString());
        }
    }

    /** Builds the report, logs it at INFO and returns its entries (highest score first). */
    public List<Entry> report() {
        List<Entry> entries = collect();
        log.info(format(entries));
        return entries;
    }

    private List<Entry> collect() {
        List<Entry> entries = new ArrayList<>();
        boolean redisUp = true;
        long offset = 0;
        while (true) {
            List<AccountRepository.UserRow> page = accounts.listByStatus(AccountStatus.ACTIVE, PAGE_SIZE, offset);
            for (AccountRepository.UserRow row : page) {
                long score = row.score();
                boolean live = false;
                if (redisUp) {
                    try {
                        var cached = store.getScore(row.id());
                        if (cached.isPresent()) {
                            score = cached.get();
                            live = true;
                        }
                    } catch (StoreUnavailableException e) {
                        // Stop asking Redis for this run: each further call would only wait for its timeout.
                        redisUp = false;
                        log.warn("Redis unavailable; score report falls back to PostgreSQL scores: {}", e.toString());
                    }
                }
                entries.add(new Entry(row.id(), row.username(), score, live));
            }
            if (page.size() < PAGE_SIZE) {
                break;
            }
            offset += PAGE_SIZE;
        }
        entries.sort(Comparator.comparingLong(Entry::score).reversed()
                .thenComparing(Entry::username, String.CASE_INSENSITIVE_ORDER)
                .thenComparingLong(Entry::id));
        return entries;
    }

    private static String format(List<Entry> entries) {
        StringBuilder sb = new StringBuilder("Score report: ").append(entries.size()).append(" active player(s)");
        int rank = 0;
        for (Entry e : entries) {
            sb.append(System.lineSeparator())
                    .append(String.format("  %4d. %-32s %d", ++rank, e.username(), e.score()));
        }
        return sb.toString();
    }
}
