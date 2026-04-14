package com.reconciliation.engine.reconciliation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * View of an internal transaction surfaced from {@code transaction_history}, narrowed
 * to just the fields the matching strategies care about. {@code amount} is signed
 * (negative for withdrawals/debits) so it lines up with {@link ExternalStatement#amount()}.
 */
public record InternalTransaction(
        UUID transactionId,
        String accountId,
        String transactionType,
        BigDecimal amount,
        String currency,
        String description,
        Instant occurredAt
) {
}
