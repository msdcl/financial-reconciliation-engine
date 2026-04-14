package com.reconciliation.engine.reconciliation;

import java.time.Instant;
import java.util.UUID;

public record ReconciliationRun(
        UUID runId,
        String status,
        Instant periodStart,
        Instant periodEnd,
        int internalCount,
        int externalCount,
        int matchedCount,
        int discrepancyCount,
        Instant startedAt,
        Instant completedAt,
        String errorMessage
) {
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";
}
