package com.reconciliation.engine.saga;

import java.util.List;

/**
 * Defines a concrete saga: its type name, the immutable context type, and the
 * ordered list of steps. The orchestrator executes steps in order; on failure
 * it compensates completed steps in reverse.
 *
 * @param <C> immutable context type carried through the saga
 */
public interface SagaDefinition<C> {

    /** Stable identifier persisted as {@code saga_state.saga_type}. */
    String sagaType();

    /** Java type of the context — used to deserialize {@code payload} on recovery. */
    Class<C> contextType();

    /** Ordered list of steps. The list MUST be stable across restarts (recovery indexes into it). */
    List<SagaStep<C, ?>> steps();
}
