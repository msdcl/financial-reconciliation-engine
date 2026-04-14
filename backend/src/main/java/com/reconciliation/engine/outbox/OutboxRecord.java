package com.reconciliation.engine.outbox;

import java.time.Instant;

public record OutboxRecord(
        long id,
        String aggregateId,
        String aggregateType,
        String eventType,
        String payload,
        long version,
        boolean published,
        Instant createdAt
) {}
