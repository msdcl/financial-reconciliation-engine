package com.reconciliation.engine.saga;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class SagaStateRepository {

    private final JdbcTemplate jdbcTemplate;

    public SagaStateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(SagaStateRecord record) {
        jdbcTemplate.update(
                """
                INSERT INTO saga_state (saga_id, saga_type, current_step, status, payload, step_results, last_error, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)
                """,
                record.sagaId(),
                record.sagaType(),
                record.currentStep(),
                record.status().name(),
                record.payloadJson(),
                record.stepResultsJson(),
                record.lastError(),
                Timestamp.from(record.createdAt()),
                Timestamp.from(record.updatedAt())
        );
    }

    public void update(UUID sagaId, int currentStep, SagaStatus status, String stepResultsJson, String lastError) {
        jdbcTemplate.update(
                """
                UPDATE saga_state
                SET current_step = ?, status = ?, step_results = ?::jsonb, last_error = ?, updated_at = ?
                WHERE saga_id = ?
                """,
                currentStep,
                status.name(),
                stepResultsJson,
                lastError,
                Timestamp.from(Instant.now()),
                sagaId
        );
    }

    public Optional<SagaStateRecord> findById(UUID sagaId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    "SELECT * FROM saga_state WHERE saga_id = ?",
                    new SagaStateRowMapper(),
                    sagaId
            ));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public List<SagaStateRecord> findUnfinished() {
        return jdbcTemplate.query(
                "SELECT * FROM saga_state WHERE status IN ('RUNNING', 'COMPENSATING') ORDER BY created_at ASC",
                new SagaStateRowMapper()
        );
    }

    private static class SagaStateRowMapper implements RowMapper<SagaStateRecord> {
        @Override
        public SagaStateRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new SagaStateRecord(
                    UUID.fromString(rs.getString("saga_id")),
                    rs.getString("saga_type"),
                    rs.getInt("current_step"),
                    SagaStatus.valueOf(rs.getString("status")),
                    rs.getString("payload"),
                    rs.getString("step_results"),
                    rs.getString("last_error"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );
        }
    }
}
