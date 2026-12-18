package dev.practice.buttonapp.repository;

import dev.practice.buttonapp.domain.RegistrationRequest;
import dev.practice.buttonapp.domain.RegistrationStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RegistrationRepository {

    private static final String COLUMNS = "id, username, password_hash, status, created_at, decided_at";

    private final JdbcClient jdbc;

    public RegistrationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static RegistrationRequest map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new RegistrationRequest(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            RegistrationStatus.valueOf(rs.getString("status")),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("decided_at", OffsetDateTime.class)
        );
    }

    public long insert(String username, String usernameKey, String passwordHash) {
        final String sql = "INSERT INTO registration_requests (username, username_key, password_hash, status) "
            + "VALUES (:u, :k, :p, 'PENDING') RETURNING id";
        return jdbc.sql(sql)
            .param("u", username)
            .param("k", usernameKey)
            .param("p", passwordHash)
            .query(Long.class)
            .single();
    }

    public Optional<RegistrationStatus> findStatusByUsernameKey(String key) {
        return jdbc.sql("SELECT status FROM registration_requests WHERE username_key = :k")
            .param("k", key)
            .query((rs, n) -> RegistrationStatus.valueOf(rs.getString("status")))
            .optional();
    }

    public Optional<RegistrationRequest> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM registration_requests WHERE id = :id")
            .param("id", id)
            .query(RegistrationRepository::map)
            .optional();
    }

    public List<RegistrationRequest> listPending(int limit, long offset) {
        final String sql = "SELECT " + COLUMNS + " FROM registration_requests WHERE status = 'PENDING' "
            + "ORDER BY id ASC LIMIT :l OFFSET :o";
        return jdbc.sql(sql)
            .param("l", limit)
            .param("o", offset)
            .query(RegistrationRepository::map)
            .list();
    }

    /** Atomic PENDING -> decision transition; false when the request was not pending. */
    public boolean decide(long id, RegistrationStatus decision, long decidedBy) {
        final String sql = "UPDATE registration_requests SET status = :s, decided_at = now(), decided_by = :by "
            + "WHERE id = :id AND status = 'PENDING'";
        return jdbc.sql(sql)
            .param("s", decision.name())
            .param("by", decidedBy)
            .param("id", id)
            .update() == 1;
    }
}
