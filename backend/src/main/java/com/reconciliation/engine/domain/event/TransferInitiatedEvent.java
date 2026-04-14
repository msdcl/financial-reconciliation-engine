package com.reconciliation.engine.domain.event;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferInitiatedEvent(
        String aggregateId,
        String targetAccountId,
        BigDecimal amount,
        String currency,
        String transferId,
        Instant occurredAt
) implements DomainEvent {
}
