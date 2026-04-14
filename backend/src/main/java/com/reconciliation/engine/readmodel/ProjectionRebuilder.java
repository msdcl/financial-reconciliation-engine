package com.reconciliation.engine.readmodel;

import com.reconciliation.engine.eventsourcing.EventEnvelope;
import com.reconciliation.engine.eventsourcing.EventStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Rebuilds read models from scratch by replaying every event in the event store.
 * Triggered manually via admin endpoint when read models drift or schema changes.
 */
@Component
public class ProjectionRebuilder {

    private static final Logger log = LoggerFactory.getLogger(ProjectionRebuilder.class);
    private static final int BATCH_SIZE = 500;

    private final EventStore eventStore;
    private final AccountBalanceRepository accountBalanceRepository;
    private final TransactionHistoryRepository transactionHistoryRepository;
    private final ReadModelProjector projector;

    public ProjectionRebuilder(EventStore eventStore,
                               AccountBalanceRepository accountBalanceRepository,
                               TransactionHistoryRepository transactionHistoryRepository,
                               ReadModelProjector projector) {
        this.eventStore = eventStore;
        this.accountBalanceRepository = accountBalanceRepository;
        this.transactionHistoryRepository = transactionHistoryRepository;
        this.projector = projector;
    }

    @Transactional
    public RebuildSummary rebuildAll() {
        log.info("Starting full projection rebuild");
        accountBalanceRepository.deleteAll();
        transactionHistoryRepository.deleteAll();

        long processed = 0;
        long afterSequence = 0;
        while (true) {
            List<EventEnvelope> batch = eventStore.loadAllEvents(afterSequence, BATCH_SIZE);
            if (batch.isEmpty()) break;
            for (EventEnvelope envelope : batch) {
                projector.project(envelope.event(), envelope.version());
                processed++;
            }
            afterSequence = batch.getLast().sequenceNo();
            if (batch.size() < BATCH_SIZE) break;
        }
        log.info("Projection rebuild complete: {} events processed", processed);
        return new RebuildSummary(processed);
    }

    public record RebuildSummary(long eventsProcessed) {}
}
