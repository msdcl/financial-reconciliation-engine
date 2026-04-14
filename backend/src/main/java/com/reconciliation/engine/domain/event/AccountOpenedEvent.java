package com.reconciliation.engine.domain.event;

import java.time.Instant;

public record AccountOpenedEvent(
        String aggregateId,
        String ownerId,
        String ownerName,
        String currency,
        Instant occurredAt
) implements DomainEvent {
}
