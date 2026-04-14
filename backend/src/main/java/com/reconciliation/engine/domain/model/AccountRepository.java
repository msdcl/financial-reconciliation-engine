package com.reconciliation.engine.domain.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.reconciliation.engine.eventsourcing.EventEnvelope;
import com.reconciliation.engine.eventsourcing.EventSerializer;
import com.reconciliation.engine.eventsourcing.EventStore;
import com.reconciliation.engine.eventsourcing.SnapshotEnvelope;
import com.reconciliation.engine.eventsourcing.SnapshotStore;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Loads and persists {@link Account} aggregates using the event store + snapshot store.
 *
 * <p>Loading: hydrate from latest snapshot (if any) and replay events after that snapshot version.
 * Saving: append uncommitted events with optimistic concurrency, then write a snapshot every
 * {@link #SNAPSHOT_FREQUENCY} events.
 */
@Repository
public class AccountRepository {

    private static final int SNAPSHOT_FREQUENCY = 50;
    private static final String AGGREGATE_TYPE = "Account";

    private final EventStore eventStore;
    private final SnapshotStore snapshotStore;
    private final EventSerializer eventSerializer;

    public AccountRepository(EventStore eventStore,
                             SnapshotStore snapshotStore,
                             EventSerializer eventSerializer) {
        this.eventStore = eventStore;
        this.snapshotStore = snapshotStore;
        this.eventSerializer = eventSerializer;
    }

    public Optional<Account> findById(String accountId) {
        Account account = new Account();
        long startVersion = 0;

        Optional<SnapshotEnvelope> snapshot = snapshotStore.loadLatestSnapshot(accountId);
        if (snapshot.isPresent()) {
            try {
                Account.AccountSnapshot state = eventSerializer.getObjectMapper()
                        .readValue(snapshot.get().stateData(), Account.AccountSnapshot.class);
                account.restoreFromSnapshot(state);
                startVersion = snapshot.get().version();
                account.setVersion(startVersion);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Corrupt snapshot for account " + accountId, e);
            }
        }

        List<EventEnvelope> events = eventStore.loadEvents(accountId, startVersion);
        if (events.isEmpty() && snapshot.isEmpty()) {
            return Optional.empty();
        }
        account.rehydrate(events.stream().map(EventEnvelope::event).toList());
        return Optional.of(account);
    }

    public Account getById(String accountId) {
        return findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));
    }

    public void save(Account account) {
        var uncommitted = account.getUncommittedEvents();
        if (uncommitted.isEmpty()) return;

        long expectedVersion = account.getVersion() - uncommitted.size();
        eventStore.appendEvents(account.getAccountId().value(), AGGREGATE_TYPE, expectedVersion, uncommitted);
        account.clearUncommittedEvents();

        if (account.getVersion() % SNAPSHOT_FREQUENCY == 0) {
            try {
                String state = eventSerializer.getObjectMapper().writeValueAsString(account.toSnapshot());
                snapshotStore.saveSnapshot(account.getAccountId().value(), AGGREGATE_TYPE, account.getVersion(), state);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Failed to serialize snapshot for " + account.getAccountId().value(), e);
            }
        }
    }
}
