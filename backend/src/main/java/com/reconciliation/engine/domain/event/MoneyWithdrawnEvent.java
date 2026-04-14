package com.reconciliation.engine.domain.event;

import java.math.BigDecimal;
import java.time.Instant;

public record MoneyWithdrawnEvent(
        String aggregateId,
        BigDecimal amount,
        String currency,
        String description,
        String idempotencyKey,
        Instant occurredAt
) implements DomainEvent {
}
