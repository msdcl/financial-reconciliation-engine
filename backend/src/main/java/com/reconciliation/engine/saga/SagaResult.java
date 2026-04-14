package com.reconciliation.engine.saga;

import java.util.UUID;

/** Outcome returned to the caller after the orchestrator runs a saga to terminal state. */
public record SagaResult(UUID sagaId, SagaStatus status, String error) {

    public boolean succeeded() {
        return status == SagaStatus.COMPLETED;
    }

    public static SagaResult completed(UUID sagaId) {
        return new SagaResult(sagaId, SagaStatus.COMPLETED, null);
    }

    public static SagaResult compensated(UUID sagaId, String error) {
        return new SagaResult(sagaId, SagaStatus.COMPENSATED, error);
    }

    public static SagaResult failed(UUID sagaId, String error) {
        return new SagaResult(sagaId, SagaStatus.FAILED, error);
    }
}
