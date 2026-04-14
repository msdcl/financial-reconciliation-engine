package com.reconciliation.engine.streams;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.DomainEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.event.MoneyWithdrawnEvent;
import com.reconciliation.engine.domain.event.TransferCompletedEvent;
import com.reconciliation.engine.domain.event.TransferFailedEvent;
import com.reconciliation.engine.domain.event.TransferInitiatedEvent;

import java.math.BigDecimal;

/**
 * Pure function that converts a DomainEvent into a TransactionDelta.
 */
public final class TransactionDeltaExtractor {

    private TransactionDeltaExtractor() {}

    public static TransactionDelta extract(DomainEvent event) {
        return switch (event) {
            case AccountOpenedEvent e -> new TransactionDelta(
                    e.aggregateId(), "AccountOpened", BigDecimal.ZERO, e.occurredAt().toEpochMilli());
            case MoneyDepositedEvent e -> new TransactionDelta(
                    e.aggregateId(), "MoneyDeposited", e.amount(), e.occurredAt().toEpochMilli());
            case MoneyWithdrawnEvent e -> new TransactionDelta(
                    e.aggregateId(), "MoneyWithdrawn", e.amount().negate(), e.occurredAt().toEpochMilli());
            case TransferInitiatedEvent e -> new TransactionDelta(
                    e.aggregateId(), "TransferInitiated", e.amount().negate(), e.occurredAt().toEpochMilli());
            case TransferCompletedEvent e -> new TransactionDelta(
                    e.aggregateId(), "TransferCompleted", e.amount(), e.occurredAt().toEpochMilli());
            case TransferFailedEvent e -> new TransactionDelta(
                    e.aggregateId(), "TransferFailed", e.amount(), e.occurredAt().toEpochMilli());
        };
    }
}
