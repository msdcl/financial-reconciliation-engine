package com.reconciliation.engine.domain.event;

import java.time.Instant;

public sealed interface DomainEvent permits
        AccountOpenedEvent,
        MoneyDepositedEvent,
        MoneyWithdrawnEvent,
        TransferInitiatedEvent,
        TransferCompletedEvent,
        TransferFailedEvent {

    String aggregateId();

    Instant occurredAt();
}
