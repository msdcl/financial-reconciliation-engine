package com.reconciliation.engine.readmodel;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Repository
public class AccountBalanceRepository {

    private final JdbcTemplate jdbcTemplate;

    public AccountBalanceRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsert(String accountId, String ownerId, String ownerName,
                       BigDecimal balance, String currency, String status, long version) {
        jdbcTemplate.update(
                """
                INSERT INTO account_balances
                    (account_id, owner_id, owner_name, balance, currency, status, last_event_version, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (account_id) DO UPDATE SET
                    owner_id = EXCLUDED.owner_id,
                    owner_name = EXCLUDED.owner_name,
                    balance = EXCLUDED.balance,
                    currency = EXCLUDED.currency,
                    status = EXCLUDED.status,
                    last_event_version = EXCLUDED.last_event_version,
                    updated_at = NOW()
                WHERE account_balances.last_event_version < EXCLUDED.last_event_version
                """,
                accountId, ownerId, ownerName, balance, currency, status, version
        );
    }

    public Optional<AccountBalanceView> findById(String accountId) {
        List<AccountBalanceView> rows = jdbcTemplate.query(
                "SELECT * FROM account_balances WHERE account_id = ?",
                new AccountBalanceRowMapper(),
                accountId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public List<AccountBalanceView> findAll() {
        return jdbcTemplate.query(
                "SELECT * FROM account_balances ORDER BY updated_at DESC",
                new AccountBalanceRowMapper()
        );
    }

    public void deleteAll() {
        jdbcTemplate.update("DELETE FROM account_balances");
    }

    private static class AccountBalanceRowMapper implements RowMapper<AccountBalanceView> {
        @Override
        public AccountBalanceView mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new AccountBalanceView(
                    rs.getString("account_id"),
                    rs.getString("owner_id"),
                    rs.getString("owner_name"),
                    rs.getBigDecimal("balance"),
                    rs.getString("currency"),
                    rs.getString("status"),
                    rs.getLong("last_event_version"),
                    rs.getTimestamp("updated_at").toInstant()
            );
        }
    }
}
