package com.reconciliation.engine.saga;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistent shape of a saga instance row from {@code saga_state}.
 * {@code stepResultsJson} is the raw JSONB blob mapping step name → serialized result.
 */
public record SagaStateRecord(
        UUID sagaId,
        String sagaType,
        int currentStep,
        SagaStatus status,
        String payloadJson,
        String stepResultsJson,
        String lastError,
        Instant createdAt,
        Instant updatedAt
) {
}
