package com.reconciliation.engine.eventsourcing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.reconciliation.engine.domain.model.Account;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Answers "what did this aggregate look like at time T?" by combining the nearest
 * snapshot taken before T with a replay of the events between that snapshot and T.
 *
 * <p>Rough cost: O(events since nearest snapshot before T), bounded by the snapshot
 * frequency configured in {@link com.reconciliation.engine.domain.model.AccountRepository}.
 */
@Service
public class TemporalQueryService {

    private final EventStore eventStore;
    private final SnapshotStore snapshotStore;
    private final EventSerializer eventSerializer;

    public TemporalQueryService(EventStore eventStore,
                                SnapshotStore snapshotStore,
                                EventSerializer eventSerializer) {
        this.eventStore = eventStore;
        this.snapshotStore = snapshotStore;
        this.eventSerializer = eventSerializer;
    }

    /**
     * Returns the state of the given account as of {@code at}, or {@link Optional#empty()}
     * if the account did not exist yet at that instant.
     */
    public Optional<Account> accountAt(String accountId, Instant at) {
        Account account = new Account();
        long startVersion = 0;

        Optional<SnapshotEnvelope> snapshot = snapshotStore.loadSnapshotBefore(accountId, at);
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

        List<EventEnvelope> events = eventStore.loadEventsBetween(accountId, startVersion, at);
        if (events.isEmpty() && snapshot.isEmpty()) {
            return Optional.empty();
        }
        account.rehydrate(events.stream().map(EventEnvelope::event).toList());
        return Optional.of(account);
    }
}
