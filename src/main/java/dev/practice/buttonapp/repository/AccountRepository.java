package dev.practice.buttonapp.repository;

import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.AuthRow;
import dev.practice.buttonapp.domain.Role;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private static final String COLUMNS = "id, username, password_hash, role, status, token_version, "
        + "score, last_login, last_active, last_press, created_at";

    public record UserRow(long id, String username, Role role, AccountStatus status, long score) {}

    public record LeaderboardRow(String username, long score) {}

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Account map(ResultSet rs, int row) throws SQLException {
        return new Account(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            Role.valueOf(rs.getString("role")),
            AccountStatus.valueOf(rs.getString("status")),
            rs.getLong("token_version"),
            rs.getLong("score"),
            rs.getObject("last_login", OffsetDateTime.class),
            rs.getObject("last_active", OffsetDateTime.class),
            rs.getObject("last_press", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    public Optional<Account> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM accounts WHERE id = :id")
            .param("id", id)
            .query(AccountRepository::map)
            .optional();
    }

    public Optional<Account> findByUsernameKey(String key) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM accounts WHERE username_key = :key")
            .param("key", key)
            .query(AccountRepository::map)
            .optional();
    }

    public boolean existsByUsernameKey(String key) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM accounts WHERE username_key = :key)")
            .param("key", key)
            .query(Boolean.class)
            .single();
    }

    /** Per-request authorization read: role and status come from PostgreSQL, never from a cache. */
    public Optional<AuthRow> findAuthRow(long id) {
        return jdbc.sql("SELECT id, username, role, status, token_version FROM accounts WHERE id = :id")
            .param("id", id)
            .query((rs, n) -> new AuthRow(
                rs.getLong("id"),
                rs.getString("username"),
                Role.valueOf(rs.getString("role")),
                AccountStatus.valueOf(rs.getString("status")),
                rs.getLong("token_version")
            )).optional();
    }

    public long insert(String username, String usernameKey, String passwordHash, Role role) {
        final String sql = "INSERT INTO accounts (username, username_key, password_hash, role, status) "
            + "VALUES (:u, :k, :p, :r, 'ACTIVE') RETURNING id";
        return jdbc.sql(sql)
            .param("u", username)
            .param("k", usernameKey)
            .param("p", passwordHash)
            .param("r", role.name())
            .query(Long.class)
            .single();
    }

    public boolean anySuperadminExists() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM accounts WHERE role = 'SUPERADMIN')")
            .query(Boolean.class)
            .single();
    }

    /** Optimistic-lock increment. Empty when another request already advanced the version. */
    public Optional<Long> incrementTokenVersionIfEquals(long id, long expected) {
        final String sql = "UPDATE accounts SET token_version = token_version + 1 "
            + "WHERE id = :id AND token_version = :expected RETURNING token_version";
        return jdbc.sql(sql)
            .param("id", id)
            .param("expected", expected)
            .query(Long.class)
            .optional();
    }

    /** Sets a new password hash and bumps the token version; returns the new version. */
    public long updatePasswordAndBumpVersion(long id, String passwordHash) {
        final String sql = "UPDATE accounts SET password_hash = :p, token_version = token_version + 1 "
            + "WHERE id = :id RETURNING token_version";
        return jdbc.sql(sql)
            .param("p", passwordHash)
            .param("id", id)
            .query(Long.class)
            .single();
    }

    public void updateLastLogin(long id) {
        jdbc.sql("UPDATE accounts SET last_login = now() WHERE id = :id")
            .param("id", id)
            .update();
    }

    public void updateStatus(long id, AccountStatus status) {
        jdbc.sql("UPDATE accounts SET status = :s WHERE id = :id")
            .param("s", status.name())
            .param("id", id)
            .update();
    }

    public void updateRole(long id, Role role) {
        jdbc.sql("UPDATE accounts SET role = :r WHERE id = :id")
            .param("r", role.name())
            .param("id", id)
            .update();
    }

    /**
     * Locks every Superadmin row (in id order, so concurrent callers cannot deadlock) and returns
     * the ids of those that are active. Must run inside a transaction.
     */
    public List<Long> lockSuperadmins() {
        final String sql = "SELECT id FROM accounts WHERE role = 'SUPERADMIN' AND status = 'ACTIVE' "
            + "ORDER BY id FOR UPDATE";
        return jdbc.sql(sql)
            .query(Long.class)
            .list();
    }

    public long countByStatus(AccountStatus status) {
        return jdbc.sql("SELECT count(*) FROM accounts WHERE status = :s")
            .param("s", status.name())
            .query(Long.class)
            .single();
    }

    public List<UserRow> listByStatus(AccountStatus status, int limit, long offset) {
        final String sql = "SELECT id, username, role, status, score FROM accounts WHERE status = :s "
            + "ORDER BY username_key ASC, id ASC LIMIT :l OFFSET :o";
        return jdbc.sql(sql)
            .param("s", status.name())
            .param("l", limit)
            .param("o", offset)
            .query((rs, n) -> new UserRow(
                rs.getLong("id"),
                rs.getString("username"),
                Role.valueOf(rs.getString("role")),
                AccountStatus.valueOf(rs.getString("status")),
                rs.getLong("score")
            )).list();
    }

    public List<LeaderboardRow> leaderboard(int limit, long offset) {
        final String sql = "SELECT username, score FROM accounts WHERE status = 'ACTIVE' "
            + "ORDER BY score DESC, username_key ASC, id ASC LIMIT :l OFFSET :o";
        return jdbc.sql(sql)
            .param("l", limit)
            .param("o", offset)
            .query((rs, n) -> new LeaderboardRow(
                rs.getString("username"),
                rs.getLong("score")
            )).list();
    }
}
