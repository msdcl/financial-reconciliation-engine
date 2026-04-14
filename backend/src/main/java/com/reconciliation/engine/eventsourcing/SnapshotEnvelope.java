package com.reconciliation.engine.eventsourcing;

import java.time.Instant;
import java.util.UUID;

public record SnapshotEnvelope(
        UUID snapshotId,
        String aggregateId,
        String aggregateType,
        String stateData,
        long version,
        Instant createdAt
) {
}
