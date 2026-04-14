package com.reconciliation.engine.domain.event;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferCompletedEvent(
        String aggregateId,
        String sourceAccountId,
        BigDecimal amount,
        String currency,
        String transferId,
        Instant occurredAt
) implements DomainEvent {
}
