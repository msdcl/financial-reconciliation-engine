package com.reconciliation.engine.eventsourcing;

import com.reconciliation.engine.domain.event.DomainEvent;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record EventEnvelope(
        UUID eventId,
        String aggregateId,
        String aggregateType,
        String eventType,
        DomainEvent event,
        Map<String, String> metadata,
        long version,
        long sequenceNo,
        Instant createdAt
) {
}
