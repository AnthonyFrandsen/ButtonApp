package dev.practice.buttonapp.store;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.error.StoreUnavailableException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * All Redis access. Cached per account: token version (tv), score, last press (lp, epoch ms) and last
 * active (la, epoch ms). Also holds the live button state. Entries that still have unflushed changes sit
 * in the {@code dirty} set and carry no TTL, so the memory eviction policy (volatile-lru) can only evict
 * clean entries.
 */
@Component
public class RedisStore {

    static final String DIRTY_KEY = "dirty";
    static final String BUTTON_KEY = "button:state";

    // KEYS: acct, button, dirty. ARGV: cooldownMs, nextPerfect(0/1), id, standardPts, perfectPts
    private static final String PRESS_LUA = """
            local score = redis.call('HGET', KEYS[1], 'score')
            local perfectField = redis.call('HGET', KEYS[2], 'perfect')
            if (not score) or (not perfectField) then return {-1} end
            local t = redis.call('TIME')
            local now = t[1] * 1000 + math.floor(t[2] / 1000)
            local lp = tonumber(redis.call('HGET', KEYS[1], 'lp') or '0')
            local cooldown = tonumber(ARGV[1])
            if now - lp < cooldown then return {0, cooldown - (now - lp)} end
            local wasPerfect = (perfectField == '1')
            local ptsStr = ARGV[4]
            if wasPerfect then ptsStr = ARGV[5] end
            local newScore = redis.call('HINCRBY', KEYS[1], 'score', ptsStr)
            local nowStr = string.format('%d', now)
            redis.call('HSET', KEYS[1], 'lp', nowStr, 'la', nowStr)
            redis.call('HSET', KEYS[2], 'perfect', ARGV[2])
            redis.call('PERSIST', KEYS[1])
            redis.call('SADD', KEYS[3], ARGV[3])
            local was = 0
            if wasPerfect then was = 1 end
            return {1, tonumber(ptsStr), newScore, was, tonumber(ARGV[2]), now}
            """;

    // KEYS: acct, dirty. ARGV: id, ttlSec, tv, score, lp, la
    private static final String LOAD_LUA = """
            redis.call('HSETNX', KEYS[1], 'tv', ARGV[3])
            redis.call('HSETNX', KEYS[1], 'score', ARGV[4])
            redis.call('HSETNX', KEYS[1], 'lp', ARGV[5])
            redis.call('HSETNX', KEYS[1], 'la', ARGV[6])
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 0 then
              redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            return 1
            """;

    // Token versions only ever increase, so a write can never lower the cached value.
    // KEYS: acct, dirty. ARGV: id, ttlSec, tv
    private static final String SET_TV_LUA = """
            local cur = tonumber(redis.call('HGET', KEYS[1], 'tv') or '-1')
            if tonumber(ARGV[3]) > cur then redis.call('HSET', KEYS[1], 'tv', ARGV[3]) end
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 0 then
              redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            return 1
            """;

    // KEYS: acct, dirty. ARGV: id, minGapMs
    private static final String TOUCH_LUA = """
            if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
            local t = redis.call('TIME')
            local now = t[1] * 1000 + math.floor(t[2] / 1000)
            local la = tonumber(redis.call('HGET', KEYS[1], 'la') or '0')
            if now - la < tonumber(ARGV[2]) then return 0 end
            redis.call('HSET', KEYS[1], 'la', string.format('%d', now))
            redis.call('PERSIST', KEYS[1])
            redis.call('SADD', KEYS[2], ARGV[1])
            return 1
            """;

    // Clears the dirty flag only if nothing changed since the flusher took its snapshot.
    // KEYS: acct, dirty. ARGV: id, ttlSec, score, lp, la ("" when absent)
    private static final String ACK_LUA = """
            local function same(field, expected)
              local v = redis.call('HGET', KEYS[1], field)
              if not v then v = '' end
              return v == expected
            end
            if same('score', ARGV[3]) and same('lp', ARGV[4]) and same('la', ARGV[5]) then
              redis.call('SREM', KEYS[2], ARGV[1])
              redis.call('EXPIRE', KEYS[1], ARGV[2])
              return 1
            end
            return 0
            """;

    @SuppressWarnings("rawtypes")
    private final RedisScript<List> pressScript = script(PRESS_LUA, List.class);

    private final RedisScript<Long> loadScript = script(LOAD_LUA, Long.class);
    private final RedisScript<Long> setTvScript = script(SET_TV_LUA, Long.class);
    private final RedisScript<Long> touchScript = script(TOUCH_LUA, Long.class);
    private final RedisScript<Long> ackScript = script(ACK_LUA, Long.class);

    private final StringRedisTemplate redis;
    private final AppProperties props;

    public RedisStore(StringRedisTemplate redis, AppProperties props) {
        this.redis = redis;
        this.props = props;
    }

    private static <T> RedisScript<T> script(String lua, Class<T> type) {
        DefaultRedisScript<T> s = new DefaultRedisScript<>(lua, type);
        return s;
    }

    public enum PressKind { OK, COOLDOWN, NEEDS_LOAD }

    public record PressOutcome(
            PressKind kind, long points, long score, boolean awardedPerfect, boolean nextPerfect, long retryAfterMs) {}

    /** A flusher's view of one dirty entry. A null field means the entry never had that value. */
    public record Snapshot(String id, Long score, Long lastPressMs, Long lastActiveMs) {}

    private static String acctKey(long id) {
        return "acct:" + id;
    }

    private long ttlSeconds() {
        return Math.max(1, props.cache().entryTtl().toSeconds());
    }

    private <T> T exec(Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw new StoreUnavailableException(e);
        }
    }

    // ---- token version ----------------------------------------------------------------------

    public Optional<Long> getTokenVersion(long id) {
        return exec(() -> {
            Object v = redis.opsForHash().get(acctKey(id), "tv");
            return v == null ? Optional.<Long>empty() : Optional.of(Long.parseLong(v.toString()));
        });
    }

    public void setTokenVersion(long id, long tokenVersion) {
        exec(() -> redis.execute(
                setTvScript,
                List.of(acctKey(id), DIRTY_KEY),
                String.valueOf(id),
                String.valueOf(ttlSeconds()),
                String.valueOf(tokenVersion)));
    }

    // ---- account cache ----------------------------------------------------------------------

    /** Fills in any missing cached fields from the database values. Never overwrites existing fields. */
    public void load(Account a) {
        exec(() -> redis.execute(
                loadScript,
                List.of(acctKey(a.id()), DIRTY_KEY),
                String.valueOf(a.id()),
                String.valueOf(ttlSeconds()),
                String.valueOf(a.tokenVersion()),
                String.valueOf(a.score()),
                String.valueOf(toMillis(a.lastPress())),
                String.valueOf(toMillis(a.lastActive()))));
    }

    public Optional<Long> getScore(long id) {
        return exec(() -> {
            Object v = redis.opsForHash().get(acctKey(id), "score");
            return v == null ? Optional.<Long>empty() : Optional.of(Long.parseLong(v.toString()));
        });
    }

    /** Best-effort last-active update, throttled by {@code activity-granularity}. */
    public void touch(long id) {
        exec(() -> redis.execute(
                touchScript,
                List.of(acctKey(id), DIRTY_KEY),
                String.valueOf(id),
                String.valueOf(props.cache().activityGranularity().toMillis())));
    }

    // ---- button -----------------------------------------------------------------------------

    public Optional<Boolean> getButtonPerfect() {
        return exec(() -> {
            Object v = redis.opsForHash().get(BUTTON_KEY, "perfect");
            return v == null ? Optional.<Boolean>empty() : Optional.of("1".equals(v.toString()));
        });
    }

    public void loadButton(boolean perfect) {
        exec(() -> redis.opsForHash().putIfAbsent(BUTTON_KEY, "perfect", perfect ? "1" : "0"));
    }

    /** Executes one atomic press. {@code nextPerfect} is the pre-rolled type for the following press. */
    @SuppressWarnings("rawtypes")
    public PressOutcome press(long id, boolean nextPerfect) {
        List result = exec(() -> redis.execute(
                pressScript,
                List.of(acctKey(id), BUTTON_KEY, DIRTY_KEY),
                String.valueOf(props.button().cooldown().toMillis()),
                nextPerfect ? "1" : "0",
                String.valueOf(id),
                String.valueOf(props.button().standardPoints()),
                String.valueOf(props.button().perfectPoints())));
        if (result == null || result.isEmpty()) {
            throw new StoreUnavailableException(new IllegalStateException("empty script result"));
        }
        long code = ((Number) result.get(0)).longValue();
        if (code == -1) {
            return new PressOutcome(PressKind.NEEDS_LOAD, 0, 0, false, false, 0);
        }
        if (code == 0) {
            return new PressOutcome(PressKind.COOLDOWN, 0, 0, false, false, ((Number) result.get(1)).longValue());
        }
        return new PressOutcome(
                PressKind.OK,
                ((Number) result.get(1)).longValue(),
                ((Number) result.get(2)).longValue(),
                ((Number) result.get(3)).longValue() == 1,
                ((Number) result.get(4)).longValue() == 1,
                0);
    }

    // ---- flush support ----------------------------------------------------------------------

    public Set<String> dirtyIds(int max) {
        return exec(() -> {
            Set<String> ids = redis.opsForSet().distinctRandomMembers(DIRTY_KEY, max);
            return ids == null ? Set.<String>of() : ids;
        });
    }

    public Snapshot snapshot(String id) {
        return exec(() -> {
            List<Object> v = redis.opsForHash().multiGet(acctKey(Long.parseLong(id)), List.<Object>of("score", "lp", "la"));
            return new Snapshot(id, parse(v.get(0)), parse(v.get(1)), parse(v.get(2)));
        });
    }

    public void ack(Snapshot s) {
        exec(() -> redis.execute(
                ackScript,
                List.of(acctKey(Long.parseLong(s.id())), DIRTY_KEY),
                s.id(),
                String.valueOf(ttlSeconds()),
                str(s.score()),
                str(s.lastPressMs()),
                str(s.lastActiveMs())));
    }

    /** Drops a dirty marker whose cache entry no longer exists. */
    public void forget(String id) {
        exec(() -> redis.opsForSet().remove(DIRTY_KEY, id));
    }

    private static Long parse(Object o) {
        return o == null ? null : Long.parseLong(o.toString());
    }

    private static String str(Long v) {
        return v == null ? "" : v.toString();
    }

    private static long toMillis(OffsetDateTime t) {
        return t == null ? 0L : t.toInstant().toEpochMilli();
    }
}
