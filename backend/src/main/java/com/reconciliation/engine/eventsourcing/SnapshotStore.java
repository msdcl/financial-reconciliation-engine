package com.reconciliation.engine.eventsourcing;

import java.time.Instant;
import java.util.Optional;

public interface SnapshotStore {

    void saveSnapshot(String aggregateId, String aggregateType, long version, String stateData);

    Optional<SnapshotEnvelope> loadLatestSnapshot(String aggregateId);

    Optional<SnapshotEnvelope> loadSnapshotBefore(String aggregateId, Instant before);
}
