package com.reconciliation.engine.reconciliation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Single line item from a bank statement. {@code amount} is signed: positive for
 * credits to the account, negative for debits. {@code accountRef} is the bank's
 * identifier and may differ from our internal account ID — matching strategies
 * handle the lookup.
 */
public record ExternalStatement(
        UUID statementId,
        String bankCode,
        String accountRef,
        String externalRef,
        BigDecimal amount,
        String currency,
        String description,
        Instant postedAt,
        boolean matched,
        UUID matchedTxnId
) {
}
