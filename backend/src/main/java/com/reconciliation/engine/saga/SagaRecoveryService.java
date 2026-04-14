package com.reconciliation.engine.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * On application boot, finds any sagas left in RUNNING or COMPENSATING state
 * (i.e. an instance crashed mid-flight) and asks the orchestrator to resume them.
 *
 * <p>Lookup happens by saga_type, so each {@link SagaDefinition} bean must have a
 * stable {@code sagaType()} value.
 */
@Component
public class SagaRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(SagaRecoveryService.class);

    private final SagaStateRepository sagaStateRepository;
    private final SagaOrchestrator orchestrator;
    private final Map<String, SagaDefinition<?>> definitionsByType;

    public SagaRecoveryService(SagaStateRepository sagaStateRepository,
                               SagaOrchestrator orchestrator,
                               List<SagaDefinition<?>> definitions) {
        this.sagaStateRepository = sagaStateRepository;
        this.orchestrator = orchestrator;
        this.definitionsByType = definitions.stream()
                .collect(Collectors.toMap(SagaDefinition::sagaType, d -> d));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverUnfinishedSagas() {
        List<SagaStateRecord> unfinished = sagaStateRepository.findUnfinished();
        if (unfinished.isEmpty()) {
            log.debug("No unfinished sagas to recover");
            return;
        }
        log.info("Recovering {} unfinished saga(s)", unfinished.size());
        for (SagaStateRecord record : unfinished) {
            SagaDefinition<?> definition = definitionsByType.get(record.sagaType());
            if (definition == null) {
                log.error("No SagaDefinition registered for type={}, skipping saga {}",
                        record.sagaType(), record.sagaId());
                continue;
            }
            try {
                resume(definition, record);
            } catch (Exception e) {
                log.error("Failed to recover saga {}: {}", record.sagaId(), e.getMessage(), e);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void resume(SagaDefinition<?> definition, SagaStateRecord record) {
        // The orchestrator's resume() is generic on the context type; the unchecked cast
        // is safe because definitionsByType matches by sagaType which uniquely identifies
        // the context type via the SagaDefinition contract.
        orchestrator.resume((SagaDefinition) definition, record);
    }
}
