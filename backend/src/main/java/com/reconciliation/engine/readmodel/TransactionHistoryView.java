package com.reconciliation.engine.readmodel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionHistoryView(
        UUID transactionId,
        String accountId,
        long eventVersion,
        String transactionType,
        BigDecimal amount,
        String currency,
        BigDecimal runningBalance,
        String description,
        String idempotencyKey,
        Instant occurredAt
) {}
