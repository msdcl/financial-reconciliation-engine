package com.reconciliation.engine.reconciliation;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class ExternalStatementRepository {

    private final JdbcTemplate jdbcTemplate;

    public ExternalStatementRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Inserts a statement; returns true if newly inserted, false if it was already present
     * (idempotent re-upload of a CSV is a real-world need).
     */
    public boolean insertIfAbsent(ExternalStatement statement) {
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO external_statements
                        (statement_id, bank_code, account_ref, external_ref, amount, currency, description, posted_at, matched, matched_txn_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    statement.statementId() != null ? statement.statementId() : UUID.randomUUID(),
                    statement.bankCode(),
                    statement.accountRef(),
                    statement.externalRef(),
                    statement.amount(),
                    statement.currency(),
                    statement.description(),
                    Timestamp.from(statement.postedAt()),
                    statement.matched(),
                    statement.matchedTxnId()
            );
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    public List<ExternalStatement> findInPeriod(Instant from, Instant to) {
        return jdbcTemplate.query(
                "SELECT * FROM external_statements WHERE posted_at >= ? AND posted_at < ? ORDER BY posted_at ASC",
                new ExternalStatementRowMapper(),
                Timestamp.from(from),
                Timestamp.from(to)
        );
    }

    public void markMatched(UUID statementId, UUID matchedTxnId) {
        jdbcTemplate.update(
                "UPDATE external_statements SET matched = TRUE, matched_txn_id = ? WHERE statement_id = ?",
                matchedTxnId, statementId
        );
    }

    public long countAll() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM external_statements", Long.class);
        return count != null ? count : 0L;
    }

    private static class ExternalStatementRowMapper implements RowMapper<ExternalStatement> {
        @Override
        public ExternalStatement mapRow(ResultSet rs, int rowNum) throws SQLException {
            String matchedTxnIdStr = rs.getString("matched_txn_id");
            return new ExternalStatement(
                    UUID.fromString(rs.getString("statement_id")),
                    rs.getString("bank_code"),
                    rs.getString("account_ref"),
                    rs.getString("external_ref"),
                    rs.getBigDecimal("amount"),
                    rs.getString("currency"),
                    rs.getString("description"),
                    rs.getTimestamp("posted_at").toInstant(),
                    rs.getBoolean("matched"),
                    matchedTxnIdStr != null ? UUID.fromString(matchedTxnIdStr) : null
            );
        }
    }
}
