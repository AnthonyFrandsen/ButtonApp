package dev.practice.buttonapp.store;

import dev.practice.buttonapp.repository.ButtonStateRepository;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Writes Redis-held score, last press, last active and the button state back to PostgreSQL in batches.
 * Token versions are written to PostgreSQL immediately and are not part of this flush.
 */
@Component
public class CacheFlusher {

    private static final Logger log = LoggerFactory.getLogger(CacheFlusher.class);
    private static final int BATCH = 1000;

    private static final String UPDATE_SQL = "UPDATE accounts SET "
            + "score = GREATEST(score, COALESCE(?, score)), "
            + "last_press = GREATEST(last_press, to_timestamp(NULLIF(?, 0) / 1000.0)), "
            + "last_active = GREATEST(last_active, to_timestamp(NULLIF(?, 0) / 1000.0)) "
            + "WHERE id = ?";

    private final RedisStore store;
    private final JdbcTemplate jdbc;
    private final ButtonStateRepository buttonState;

    public CacheFlusher(RedisStore store, JdbcTemplate jdbc, ButtonStateRepository buttonState) {
        this.store = store;
        this.jdbc = jdbc;
        this.buttonState = buttonState;
    }

    @Scheduled(fixedDelayString = "${app.cache.flush-interval}")
    public void scheduledFlush() {
        try {
            flush();
        } catch (RuntimeException e) {
            log.warn("Cache flush failed; will retry next cycle: {}", e.toString());
        }
    }

    @PreDestroy
    void flushOnShutdown() {
        scheduledFlush();
    }

    /** Flushes everything currently dirty. Returns the number of accounts written. */
    public int flush() {
        int total = 0;
        while (true) {
            Set<String> ids = store.dirtyIds(BATCH);
            if (ids.isEmpty()) {
                break;
            }
            List<RedisStore.Snapshot> snapshots = new ArrayList<>();
            for (String id : ids) {
                RedisStore.Snapshot s = store.snapshot(id);
                if (s.score() == null && s.lastPressMs() == null && s.lastActiveMs() == null) {
                    store.forget(id);
                } else {
                    snapshots.add(s);
                }
            }
            if (snapshots.isEmpty()) {
                continue;
            }
            List<Object[]> args = new ArrayList<>(snapshots.size());
            for (RedisStore.Snapshot s : snapshots) {
                args.add(new Object[] {s.score(), s.lastPressMs(), s.lastActiveMs(), Long.parseLong(s.id())});
            }
            jdbc.batchUpdate(
                    UPDATE_SQL,
                    args,
                    new int[] {java.sql.Types.BIGINT, java.sql.Types.BIGINT, java.sql.Types.BIGINT, java.sql.Types.BIGINT});
            for (RedisStore.Snapshot s : snapshots) {
                store.ack(s);
            }
            total += snapshots.size();
            if (ids.size() < BATCH) {
                break;
            }
        }
        flushButton();
        return total;
    }

    private void flushButton() {
        store.getButtonPerfect().ifPresent(buttonState::setPerfect);
    }
}
