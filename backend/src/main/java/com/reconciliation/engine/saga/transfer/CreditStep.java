package com.reconciliation.engine.saga.transfer;

import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.domain.model.AccountRepository;
import com.reconciliation.engine.saga.SagaStep;
import org.springframework.stereotype.Component;

/**
 * Step 2: credit the target account by emitting a {@code TransferCompletedEvent}.
 * Compensation: emit a withdrawal of the same amount on the target so it returns
 * to its pre-credit balance. (We use {@code withdraw} because there's no inverse
 * of TransferCompleted in the event model — the saga's failure path is symmetric
 * via business compensation, not event-level rollback.)
 */
@Component
public class CreditStep implements SagaStep<TransferSagaContext, CreditStep.Result> {

    public record Result(long targetVersionAfterCredit) {}

    private final AccountRepository accountRepository;

    public CreditStep(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public String name() {
        return "credit";
    }

    @Override
    public Class<Result> resultType() {
        return Result.class;
    }

    @Override
    public Result execute(TransferSagaContext context) {
        Account target = accountRepository.getById(context.targetAccountId());
        target.completeTransferCredit(context.sourceAccountId(), context.amount(), context.transferId());
        accountRepository.save(target);
        return new Result(target.getVersion());
    }

    @Override
    public void compensate(TransferSagaContext context, Result result) {
        Account target = accountRepository.getById(context.targetAccountId());
        target.withdraw(context.amount(), "Compensating credit for transfer " + context.transferId(),
                "compensate-" + context.transferId());
        accountRepository.save(target);
    }
}
