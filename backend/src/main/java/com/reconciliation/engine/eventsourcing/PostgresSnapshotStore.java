package com.reconciliation.engine.eventsourcing;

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
public class PostgresSnapshotStore implements SnapshotStore {

    private final JdbcTemplate jdbcTemplate;

    public PostgresSnapshotStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void saveSnapshot(String aggregateId, String aggregateType, long version, String stateData) {
        jdbcTemplate.update(
                """
                INSERT INTO snapshots (snapshot_id, aggregate_id, aggregate_type, state_data, version, created_at)
                VALUES (?, ?, ?, ?::jsonb, ?, NOW())
                ON CONFLICT (aggregate_id, aggregate_type)
                DO UPDATE SET state_data = EXCLUDED.state_data, version = EXCLUDED.version, created_at = NOW()
                """,
                UUID.randomUUID(),
                aggregateId,
                aggregateType,
                stateData,
                version
        );
    }

    @Override
    public Optional<SnapshotEnvelope> loadLatestSnapshot(String aggregateId) {
        List<SnapshotEnvelope> results = jdbcTemplate.query(
                "SELECT * FROM snapshots WHERE aggregate_id = ? ORDER BY version DESC LIMIT 1",
                new SnapshotRowMapper(),
                aggregateId
        );
        return results.isEmpty() ? Optional.empty() : Optional.of(results.getFirst());
    }

    @Override
    public Optional<SnapshotEnvelope> loadSnapshotBefore(String aggregateId, Instant before) {
        List<SnapshotEnvelope> results = jdbcTemplate.query(
                "SELECT * FROM snapshots WHERE aggregate_id = ? AND created_at <= ? ORDER BY version DESC LIMIT 1",
                new SnapshotRowMapper(),
                aggregateId,
                Timestamp.from(before)
        );
        return results.isEmpty() ? Optional.empty() : Optional.of(results.getFirst());
    }

    private static class SnapshotRowMapper implements RowMapper<SnapshotEnvelope> {
        @Override
        public SnapshotEnvelope mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new SnapshotEnvelope(
                    UUID.fromString(rs.getString("snapshot_id")),
                    rs.getString("aggregate_id"),
                    rs.getString("aggregate_type"),
                    rs.getString("state_data"),
                    rs.getLong("version"),
                    rs.getTimestamp("created_at").toInstant()
            );
        }
    }
}
