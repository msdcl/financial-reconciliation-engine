package com.reconciliation.engine.saga.transfer;

import com.reconciliation.engine.saga.SagaDefinition;
import com.reconciliation.engine.saga.SagaStep;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Concrete saga: DebitStep → CreditStep → NotifyStep.
 *
 * <p>Step ordering MUST be stable across releases — {@link com.reconciliation.engine.saga.SagaRecoveryService}
 * resumes a saga by indexing into this list using the persisted {@code current_step}.
 */
@Component
public class TransferSagaDefinition implements SagaDefinition<TransferSagaContext> {

    public static final String SAGA_TYPE = "TransferSaga";

    private final List<SagaStep<TransferSagaContext, ?>> steps;

    public TransferSagaDefinition(DebitStep debitStep, CreditStep creditStep, NotifyStep notifyStep) {
        this.steps = List.of(debitStep, creditStep, notifyStep);
    }

    @Override
    public String sagaType() {
        return SAGA_TYPE;
    }

    @Override
    public Class<TransferSagaContext> contextType() {
        return TransferSagaContext.class;
    }

    @Override
    public List<SagaStep<TransferSagaContext, ?>> steps() {
        return steps;
    }
}
