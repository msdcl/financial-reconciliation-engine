package com.reconciliation.engine.api.idempotency;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

@Repository
public class IdempotencyRepository {

    private final JdbcTemplate jdbcTemplate;

    public IdempotencyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<IdempotencyRecord> find(String key) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    "SELECT * FROM idempotency_keys WHERE key = ? AND expires_at > NOW()",
                    new IdempotencyRowMapper(),
                    key
            ));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public void save(String key, String method, String path, int status,
                     String responseBody, Instant expiresAt) {
        jdbcTemplate.update(
                """
                INSERT INTO idempotency_keys (key, request_method, request_path, response_status, response_body, expires_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT (key) DO NOTHING
                """,
                key, method, path, status, responseBody, Timestamp.from(expiresAt)
        );
    }

    public int purgeExpired() {
        return jdbcTemplate.update("DELETE FROM idempotency_keys WHERE expires_at <= NOW()");
    }

    private static class IdempotencyRowMapper implements RowMapper<IdempotencyRecord> {
        @Override
        public IdempotencyRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new IdempotencyRecord(
                    rs.getString("key"),
                    rs.getString("request_method"),
                    rs.getString("request_path"),
                    rs.getInt("response_status"),
                    rs.getString("response_body"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("expires_at").toInstant()
            );
        }
    }
}
