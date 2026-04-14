package com.reconciliation.engine.eventsourcing;

public class OptimisticLockingException extends RuntimeException {

    public OptimisticLockingException(String aggregateId, long expectedVersion) {
        super("Optimistic locking conflict for aggregate %s at version %d"
                .formatted(aggregateId, expectedVersion));
    }
}
