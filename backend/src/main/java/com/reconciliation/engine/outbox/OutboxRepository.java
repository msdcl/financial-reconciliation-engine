package com.reconciliation.engine.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

@Repository
public class OutboxRepository {

    private final JdbcTemplate jdbcTemplate;

    public OutboxRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void append(String aggregateId, String aggregateType, String eventType, String payload, long version) {
        jdbcTemplate.update(
                """
                INSERT INTO outbox (aggregate_id, aggregate_type, event_type, payload, version, published)
                VALUES (?, ?, ?, ?::jsonb, ?, FALSE)
                """,
                aggregateId, aggregateType, eventType, payload, version
        );
    }

    public List<OutboxRecord> fetchUnpublished(int batchSize) {
        return jdbcTemplate.query(
                """
                SELECT id, aggregate_id, aggregate_type, event_type, payload, version, published, created_at
                FROM outbox
                WHERE published = FALSE
                ORDER BY id ASC
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """,
                new OutboxRowMapper(),
                batchSize
        );
    }

    public void markPublished(List<Long> ids) {
        if (ids.isEmpty()) return;
        jdbcTemplate.update(
                "UPDATE outbox SET published = TRUE, published_at = NOW() WHERE id = ANY(?)",
                (java.sql.PreparedStatement ps) -> ps.setArray(
                        1,
                        ps.getConnection().createArrayOf("BIGINT", ids.toArray())
                )
        );
    }

    public long countUnpublished() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox WHERE published = FALSE", Long.class);
        return count != null ? count : 0L;
    }

    private static class OutboxRowMapper implements RowMapper<OutboxRecord> {
        @Override
        public OutboxRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new OutboxRecord(
                    rs.getLong("id"),
                    rs.getString("aggregate_id"),
                    rs.getString("aggregate_type"),
                    rs.getString("event_type"),
                    rs.getString("payload"),
                    rs.getLong("version"),
                    rs.getBoolean("published"),
                    rs.getTimestamp("created_at").toInstant()
            );
        }
    }
}
