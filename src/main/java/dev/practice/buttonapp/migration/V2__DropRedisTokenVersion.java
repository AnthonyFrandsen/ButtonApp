package dev.practice.buttonapp.migration;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Removes the retired token-version field ({@code tv}) from every cached account hash.
 *
 * <p>PostgreSQL is now the only authority for token versions and nothing updates {@code tv} any more. A leftover
 * value would go stale as soon as the database version moves, and a pre-change instance (during a rollout or
 * after a rollback) would trust it on its fast path and accept a superseded token. Without the field, such an
 * instance falls back to PostgreSQL.
 *
 * <p>A Spring bean so Flyway can be given the Redis template; Spring Boot hands every {@code JavaMigration} bean
 * to Flyway, which records it in {@code flyway_schema_history} like the SQL migrations. If Redis is unreachable
 * the migration fails, startup aborts and it is retried on the next start. Deleting the field is idempotent.
 */
@Component
public class V2__DropRedisTokenVersion extends BaseJavaMigration {

    static final String FIELD = "tv";
    private static final byte[] FIELD_BYTES = FIELD.getBytes(UTF_8);
    private static final String PATTERN = "acct:*";
    private static final int BATCH = 500;

    private final StringRedisTemplate redis;

    public V2__DropRedisTokenVersion(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void migrate(Context context) {
        dropTokenVersionFields();
    }

    /** Deletes {@code tv} from every {@code acct:*} hash. Returns the number of fields removed. */
    public long dropTokenVersionFields() {
        long removed = 0;
        List<String> batch = new ArrayList<>(BATCH);
        try (Cursor<String> keys = redis.scan(ScanOptions.scanOptions().match(PATTERN).count(BATCH).build())) {
            while (keys.hasNext()) {
                batch.add(keys.next());
                if (batch.size() == BATCH) {
                    removed += hdel(batch);
                    batch.clear();
                }
            }
        }
        if (!batch.isEmpty()) {
            removed += hdel(batch);
        }
        return removed;
    }

    private long hdel(List<String> keys) {
        List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (String key : keys) {
                connection.hashCommands().hDel(key.getBytes(UTF_8), FIELD_BYTES);
            }
            return null;
        });
        return results.stream().mapToLong(r -> ((Number) r).longValue()).sum();
    }
}
