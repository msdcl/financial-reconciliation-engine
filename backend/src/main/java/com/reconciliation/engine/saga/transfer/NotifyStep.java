package com.reconciliation.engine.saga.transfer;

import com.reconciliation.engine.saga.SagaStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Step 3: notify (just logs in this build — a real impl would publish to a notification
 * topic or call a webhook). Compensation is a no-op since the previous successful
 * notification can't be "unsent"; the user simply receives a follow-up failure notice.
 */
@Component
public class NotifyStep implements SagaStep<TransferSagaContext, NotifyStep.Result> {

    public record Result(Instant notifiedAt) {}

    private static final Logger log = LoggerFactory.getLogger(NotifyStep.class);

    @Override
    public String name() {
        return "notify";
    }

    @Override
    public Class<Result> resultType() {
        return Result.class;
    }

    @Override
    public Result execute(TransferSagaContext context) {
        log.info("Transfer {} completed: {} → {} amount={} ref={}",
                context.transferId(),
                context.sourceAccountId(),
                context.targetAccountId(),
                context.amount(),
                context.reference());
        return new Result(Instant.now());
    }

    @Override
    public void compensate(TransferSagaContext context, Result result) {
        log.info("Transfer {} cancelled — would send cancellation notification", context.transferId());
    }
}
