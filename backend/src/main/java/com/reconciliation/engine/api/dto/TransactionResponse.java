package com.reconciliation.engine.api.dto;

import com.reconciliation.engine.readmodel.TransactionHistoryView;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID transactionId,
        String accountId,
        long eventVersion,
        String transactionType,
        BigDecimal amount,
        String currency,
        BigDecimal runningBalance,
        String description,
        Instant occurredAt
) {
    public static TransactionResponse from(TransactionHistoryView v) {
        return new TransactionResponse(
                v.transactionId(),
                v.accountId(),
                v.eventVersion(),
                v.transactionType(),
                v.amount(),
                v.currency(),
                v.runningBalance(),
                v.description(),
                v.occurredAt()
        );
    }
}
