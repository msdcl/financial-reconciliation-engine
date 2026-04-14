package com.reconciliation.engine.saga.transfer;

import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.domain.model.AccountRepository;
import com.reconciliation.engine.saga.SagaStep;
import org.springframework.stereotype.Component;

/**
 * Step 1: debit the source account by emitting a {@code TransferInitiatedEvent}.
 * Compensation: emit a {@code TransferFailedEvent} on the source, which the
 * Account aggregate handles by re-crediting the amount.
 */
@Component
public class DebitStep implements SagaStep<TransferSagaContext, DebitStep.Result> {

    public record Result(long sourceVersionAfterDebit) {}

    private final AccountRepository accountRepository;

    public DebitStep(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public String name() {
        return "debit";
    }

    @Override
    public Class<Result> resultType() {
        return Result.class;
    }

    @Override
    public Result execute(TransferSagaContext context) {
        Account source = accountRepository.getById(context.sourceAccountId());
        source.initiateTransferDebit(context.targetAccountId(), context.amount(), context.transferId());
        accountRepository.save(source);
        return new Result(source.getVersion());
    }

    @Override
    public void compensate(TransferSagaContext context, Result result) {
        Account source = accountRepository.getById(context.sourceAccountId());
        source.failTransfer(context.targetAccountId(), context.amount(), context.transferId(),
                "Compensating debit");
        accountRepository.save(source);
    }
}
