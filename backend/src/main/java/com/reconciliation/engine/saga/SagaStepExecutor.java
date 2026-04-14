package com.reconciliation.engine.saga;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wraps a single {@link SagaStep#execute(Object)} call in its own REQUIRES_NEW
 * transaction. Lives in a separate bean so the {@code @Transactional} proxy
 * actually fires (self-invocation from the orchestrator would bypass it).
 *
 * <p>Each step's event_store + outbox writes commit independently. A later step's
 * failure does NOT roll back earlier steps — those are reversed by compensation.
 */
@Component
public class SagaStepExecutor {

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public <C, R> R execute(SagaStep<C, R> step, C context) {
        return step.execute(context);
    }
}
