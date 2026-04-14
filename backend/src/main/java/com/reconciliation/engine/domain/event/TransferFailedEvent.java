package com.reconciliation.engine.domain.event;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferFailedEvent(
        String aggregateId,
        String targetAccountId,
        BigDecimal amount,
        String currency,
        String transferId,
        String reason,
        Instant occurredAt
) implements DomainEvent {
}
