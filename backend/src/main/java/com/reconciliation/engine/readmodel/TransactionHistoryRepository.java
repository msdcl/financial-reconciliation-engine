package com.reconciliation.engine.readmodel;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class TransactionHistoryRepository {

    private final JdbcTemplate jdbcTemplate;

    public TransactionHistoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Idempotent insert. Returns true if the row was inserted, false if it was already present
     * (duplicate (account_id, event_version)).
     */
    public boolean insertIfAbsent(String accountId, long eventVersion, String transactionType,
                                  BigDecimal amount, String currency, BigDecimal runningBalance,
                                  String description, String idempotencyKey, Instant occurredAt) {
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO transaction_history
                        (transaction_id, account_id, event_version, transaction_type, amount, currency,
                         running_balance, description, idempotency_key, occurred_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID(),
                    accountId,
                    eventVersion,
                    transactionType,
                    amount,
                    currency,
                    runningBalance,
                    description,
                    idempotencyKey,
                    Timestamp.from(occurredAt)
            );
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    public List<TransactionHistoryView> findInPeriod(Instant from, Instant to) {
        return jdbcTemplate.query(
                """
                SELECT * FROM transaction_history
                WHERE occurred_at >= ? AND occurred_at < ?
                ORDER BY occurred_at ASC
                """,
                new TransactionHistoryRowMapper(),
                Timestamp.from(from), Timestamp.from(to)
        );
    }

    public List<TransactionHistoryView> findByAccount(String accountId, int limit, int offset) {
        return jdbcTemplate.query(
                """
                SELECT * FROM transaction_history
                WHERE account_id = ?
                ORDER BY occurred_at DESC, event_version DESC
                LIMIT ? OFFSET ?
                """,
                new TransactionHistoryRowMapper(),
                accountId, limit, offset
        );
    }

    public void deleteAll() {
        jdbcTemplate.update("DELETE FROM transaction_history");
    }

    private static class TransactionHistoryRowMapper implements RowMapper<TransactionHistoryView> {
        @Override
        public TransactionHistoryView mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new TransactionHistoryView(
                    UUID.fromString(rs.getString("transaction_id")),
                    rs.getString("account_id"),
                    rs.getLong("event_version"),
                    rs.getString("transaction_type"),
                    rs.getBigDecimal("amount"),
                    rs.getString("currency"),
                    rs.getBigDecimal("running_balance"),
                    rs.getString("description"),
                    rs.getString("idempotency_key"),
                    rs.getTimestamp("occurred_at").toInstant()
            );
        }
    }
}
