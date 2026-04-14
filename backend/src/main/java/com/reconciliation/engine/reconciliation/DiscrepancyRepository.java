package com.reconciliation.engine.reconciliation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Repository
public class DiscrepancyRepository {

    private final JdbcTemplate jdbcTemplate;

    public DiscrepancyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public UUID insert(UUID runId, DiscrepancyType type, String accountId,
                       UUID internalTxnId, UUID externalStmtId,
                       java.math.BigDecimal amountDiff, String detailsJson) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO discrepancies
                    (discrepancy_id, run_id, type, status, account_id, internal_txn_id, external_stmt_id, amount_diff, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                """,
                id, runId, type.name(), DiscrepancyStatus.OPEN.name(),
                accountId, internalTxnId, externalStmtId, amountDiff, detailsJson
        );
        return id;
    }

    public List<Discrepancy> findByRun(UUID runId) {
        return jdbcTemplate.query(
                "SELECT * FROM discrepancies WHERE run_id = ? ORDER BY created_at ASC",
                new DiscrepancyRowMapper(),
                runId
        );
    }

    public List<Discrepancy> findByStatus(DiscrepancyStatus status) {
        return jdbcTemplate.query(
                "SELECT * FROM discrepancies WHERE status = ? ORDER BY created_at DESC",
                new DiscrepancyRowMapper(),
                status.name()
        );
    }

    public void updateStatus(UUID discrepancyId, DiscrepancyStatus status, String resolvedBy) {
        jdbcTemplate.update(
                """
                UPDATE discrepancies
                SET status = ?,
                    resolved_at = CASE WHEN ? = 'RESOLVED' THEN NOW() ELSE resolved_at END,
                    resolved_by = COALESCE(?, resolved_by)
                WHERE discrepancy_id = ?
                """,
                status.name(), status.name(), resolvedBy, discrepancyId
        );
    }

    private static class DiscrepancyRowMapper implements RowMapper<Discrepancy> {
        @Override
        public Discrepancy mapRow(ResultSet rs, int rowNum) throws SQLException {
            Timestamp resolvedAt = rs.getTimestamp("resolved_at");
            String internalTxnId = rs.getString("internal_txn_id");
            String externalStmtId = rs.getString("external_stmt_id");
            return new Discrepancy(
                    UUID.fromString(rs.getString("discrepancy_id")),
                    UUID.fromString(rs.getString("run_id")),
                    DiscrepancyType.valueOf(rs.getString("type")),
                    DiscrepancyStatus.valueOf(rs.getString("status")),
                    rs.getString("account_id"),
                    internalTxnId != null ? UUID.fromString(internalTxnId) : null,
                    externalStmtId != null ? UUID.fromString(externalStmtId) : null,
                    rs.getBigDecimal("amount_diff"),
                    rs.getString("details"),
                    rs.getTimestamp("created_at").toInstant(),
                    resolvedAt != null ? resolvedAt.toInstant() : null,
                    rs.getString("resolved_by")
            );
        }
    }
}
