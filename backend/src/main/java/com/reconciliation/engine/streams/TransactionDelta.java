package com.reconciliation.engine.streams;

import java.math.BigDecimal;

/**
 * Normalized transaction event for stream processing.
 * Positive delta = credit, negative = debit, zero = no balance change (e.g., AccountOpened, TransferFailed).
 */
public record TransactionDelta(
        String accountId,
        String eventType,
        BigDecimal delta,
        long timestampMillis
) {}
