package com.reconciliation.engine.reconciliation;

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
public class ReconciliationRunRepository {

    private final JdbcTemplate jdbcTemplate;

    public ReconciliationRunRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public UUID createRun(Instant periodStart, Instant periodEnd) {
        UUID runId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO reconciliation_runs (run_id, status, period_start, period_end, started_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                runId,
                ReconciliationRun.STATUS_RUNNING,
                Timestamp.from(periodStart),
                Timestamp.from(periodEnd),
                Timestamp.from(Instant.now())
        );
        return runId;
    }

    public void completeRun(UUID runId, int internalCount, int externalCount,
                            int matchedCount, int discrepancyCount) {
        jdbcTemplate.update(
                """
                UPDATE reconciliation_runs
                SET status = ?, internal_count = ?, external_count = ?,
                    matched_count = ?, discrepancy_count = ?, completed_at = ?
                WHERE run_id = ?
                """,
                ReconciliationRun.STATUS_COMPLETED,
                internalCount, externalCount, matchedCount, discrepancyCount,
                Timestamp.from(Instant.now()),
                runId
        );
    }

    public void failRun(UUID runId, String errorMessage) {
        jdbcTemplate.update(
                "UPDATE reconciliation_runs SET status = ?, error_message = ?, completed_at = ? WHERE run_id = ?",
                ReconciliationRun.STATUS_FAILED, errorMessage, Timestamp.from(Instant.now()), runId
        );
    }

    public List<ReconciliationRun> findRecent(int limit) {
        return jdbcTemplate.query(
                "SELECT * FROM reconciliation_runs ORDER BY started_at DESC LIMIT ?",
                new RunRowMapper(),
                limit
        );
    }

    public Optional<ReconciliationRun> findById(UUID runId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    "SELECT * FROM reconciliation_runs WHERE run_id = ?",
                    new RunRowMapper(),
                    runId
            ));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    private static class RunRowMapper implements RowMapper<ReconciliationRun> {
        @Override
        public ReconciliationRun mapRow(ResultSet rs, int rowNum) throws SQLException {
            Timestamp completedAt = rs.getTimestamp("completed_at");
            return new ReconciliationRun(
                    UUID.fromString(rs.getString("run_id")),
                    rs.getString("status"),
                    rs.getTimestamp("period_start").toInstant(),
                    rs.getTimestamp("period_end").toInstant(),
                    rs.getInt("internal_count"),
                    rs.getInt("external_count"),
                    rs.getInt("matched_count"),
                    rs.getInt("discrepancy_count"),
                    rs.getTimestamp("started_at").toInstant(),
                    completedAt != null ? completedAt.toInstant() : null,
                    rs.getString("error_message")
            );
        }
    }
}
