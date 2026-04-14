package com.reconciliation.engine.eventsourcing;

import com.reconciliation.engine.domain.event.DomainEvent;
import com.reconciliation.engine.outbox.OutboxRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Repository
public class PostgresEventStore implements EventStore {

    private final JdbcTemplate jdbcTemplate;
    private final EventSerializer eventSerializer;
    private final OutboxRepository outboxRepository;

    public PostgresEventStore(JdbcTemplate jdbcTemplate,
                              EventSerializer eventSerializer,
                              OutboxRepository outboxRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.eventSerializer = eventSerializer;
        this.outboxRepository = outboxRepository;
    }

    @Override
    @Transactional
    public void appendEvents(String aggregateId, String aggregateType, long expectedVersion,
                             List<DomainEvent> events) {
        if (events.isEmpty()) return;

        long currentVersion = expectedVersion;
        for (DomainEvent event : events) {
            currentVersion++;
            String eventType = eventSerializer.eventTypeName(event);
            String eventData = eventSerializer.serialize(event);

            try {
                jdbcTemplate.update(
                        """
                        INSERT INTO event_store (event_id, aggregate_id, aggregate_type, event_type, event_data, version, created_at)
                        VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)
                        """,
                        UUID.randomUUID(),
                        aggregateId,
                        aggregateType,
                        eventType,
                        eventData,
                        currentVersion,
                        Timestamp.from(event.occurredAt())
                );
            } catch (DuplicateKeyException e) {
                throw new OptimisticLockingException(aggregateId, expectedVersion);
            }

            // Outbox write in same transaction — guarantees at-least-once delivery to Kafka
            outboxRepository.append(aggregateId, aggregateType, eventType, eventData, currentVersion);
        }
    }

    @Override
    public List<EventEnvelope> loadEvents(String aggregateId) {
        return jdbcTemplate.query(
                "SELECT * FROM event_store WHERE aggregate_id = ? ORDER BY version ASC",
                new EventEnvelopeRowMapper(),
                aggregateId
        );
    }

    @Override
    public List<EventEnvelope> loadEvents(String aggregateId, long afterVersion) {
        return jdbcTemplate.query(
                "SELECT * FROM event_store WHERE aggregate_id = ? AND version > ? ORDER BY version ASC",
                new EventEnvelopeRowMapper(),
                aggregateId,
                afterVersion
        );
    }

    @Override
    public List<EventEnvelope> loadEventsBefore(String aggregateId, Instant before) {
        return jdbcTemplate.query(
                "SELECT * FROM event_store WHERE aggregate_id = ? AND created_at <= ? ORDER BY version ASC",
                new EventEnvelopeRowMapper(),
                aggregateId,
                Timestamp.from(before)
        );
    }

    @Override
    public List<EventEnvelope> loadEventsBetween(String aggregateId, long afterVersion, Instant before) {
        return jdbcTemplate.query(
                "SELECT * FROM event_store WHERE aggregate_id = ? AND version > ? AND created_at <= ? ORDER BY version ASC",
                new EventEnvelopeRowMapper(),
                aggregateId,
                afterVersion,
                Timestamp.from(before)
        );
    }

    @Override
    public List<EventEnvelope> loadAllEvents(long afterSequence, int batchSize) {
        return jdbcTemplate.query(
                "SELECT * FROM event_store WHERE sequence_no > ? ORDER BY sequence_no ASC LIMIT ?",
                new EventEnvelopeRowMapper(),
                afterSequence,
                batchSize
        );
    }

    private class EventEnvelopeRowMapper implements RowMapper<EventEnvelope> {
        @Override
        public EventEnvelope mapRow(ResultSet rs, int rowNum) throws SQLException {
            String eventType = rs.getString("event_type");
            String eventData = rs.getString("event_data");
            DomainEvent event = eventSerializer.deserialize(eventData, eventType);

            return new EventEnvelope(
                    UUID.fromString(rs.getString("event_id")),
                    rs.getString("aggregate_id"),
                    rs.getString("aggregate_type"),
                    eventType,
                    event,
                    Collections.emptyMap(),
                    rs.getLong("version"),
                    rs.getLong("sequence_no"),
                    rs.getTimestamp("created_at").toInstant()
            );
        }
    }
}
