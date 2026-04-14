package com.reconciliation.engine.saga;

/**
 * Lifecycle states for a saga instance.
 *
 * <pre>
 *   RUNNING ──success──▶ COMPLETED
 *      │
 *      └──failure──▶ COMPENSATING ──▶ COMPENSATED
 *                                 └──▶ FAILED (compensation also failed)
 * </pre>
 */
public enum SagaStatus {
    RUNNING,
    COMPLETED,
    COMPENSATING,
    COMPENSATED,
    FAILED
}
