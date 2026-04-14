package com.reconciliation.engine.saga;

/**
 * One step in a saga. Each step takes a typed context and produces a result that
 * the orchestrator persists into {@code step_results}. On failure of a later step,
 * the orchestrator calls {@link #compensate(Object, Object)} on every previously
 * executed step in reverse order.
 *
 * @param <C> immutable saga context type
 * @param <R> result of executing this step (must be JSON-serializable)
 */
public interface SagaStep<C, R> {

    /** Stable identifier used as the key in the persisted {@code step_results} JSON. */
    String name();

    /** Type of the result, used to deserialize from {@code step_results} during compensation/recovery. */
    Class<R> resultType();

    /** Execute the step. Throws on failure to trigger compensation. */
    R execute(C context);

    /** Reverse the effect of {@link #execute(Object)}. Should be idempotent. */
    void compensate(C context, R result);
}
