package com.reconciliation.engine.eventsourcing;

import com.reconciliation.engine.domain.event.DomainEvent;

import java.time.Instant;
import java.util.List;

public interface EventStore {

    void appendEvents(String aggregateId, String aggregateType, long expectedVersion, List<DomainEvent> events);

    List<EventEnvelope> loadEvents(String aggregateId);

    List<EventEnvelope> loadEvents(String aggregateId, long afterVersion);

    List<EventEnvelope> loadEventsBefore(String aggregateId, Instant before);

    List<EventEnvelope> loadEventsBetween(String aggregateId, long afterVersion, Instant before);

    List<EventEnvelope> loadAllEvents(long afterSequence, int batchSize);
}
