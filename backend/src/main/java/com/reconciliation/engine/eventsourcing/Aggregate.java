package com.reconciliation.engine.eventsourcing;

import com.reconciliation.engine.domain.event.DomainEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class Aggregate {

    private final List<DomainEvent> uncommittedEvents = new ArrayList<>();
    private long version = 0;

    public long getVersion() {
        return version;
    }

    /**
     * Restores the version after rehydrating from a snapshot. Subsequent {@link #rehydrate(List)}
     * calls will continue incrementing from this baseline.
     */
    public void setVersion(long version) {
        this.version = version;
    }

    public List<DomainEvent> getUncommittedEvents() {
        return Collections.unmodifiableList(uncommittedEvents);
    }

    public void clearUncommittedEvents() {
        uncommittedEvents.clear();
    }

    protected void apply(DomainEvent event) {
        mutate(event);
        this.version++;
        this.uncommittedEvents.add(event);
    }

    public void rehydrate(List<DomainEvent> history) {
        for (DomainEvent event : history) {
            mutate(event);
            this.version++;
        }
    }

    protected abstract void mutate(DomainEvent event);

    public abstract String getAggregateType();
}
