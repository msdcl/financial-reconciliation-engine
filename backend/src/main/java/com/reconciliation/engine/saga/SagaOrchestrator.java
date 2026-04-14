package com.reconciliation.engine.saga;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reconciliation.engine.observability.BusinessMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Generic saga orchestrator. Persists state per step so a crashed orchestrator can
 * resume by inspecting the row's {@code current_step} and {@code status}.
 *
 * <p>Step persistence is intentionally NOT inside the same transaction as
 * {@link SagaStep#execute(Object)} — each step typically writes its own aggregate
 * via the event store, and we want that aggregate write to commit independently
 * so its outbox row gets published even if a later step fails.
 */
@Component
public class SagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SagaOrchestrator.class);

    private final SagaStateRepository sagaStateRepository;
    private final SagaStepExecutor stepExecutor;
    private final BusinessMetrics metrics;
    private final ObjectMapper objectMapper;

    public SagaOrchestrator(SagaStateRepository sagaStateRepository,
                            SagaStepExecutor stepExecutor,
                            BusinessMetrics metrics) {
        this.sagaStateRepository = sagaStateRepository;
        this.stepExecutor = stepExecutor;
        this.metrics = metrics;
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public <C> SagaResult start(SagaDefinition<C> definition, C context) {
        UUID sagaId = UUID.randomUUID();
        Instant now = Instant.now();

        String payloadJson = serialize(context);
        sagaStateRepository.insert(new SagaStateRecord(
                sagaId,
                definition.sagaType(),
                0,
                SagaStatus.RUNNING,
                payloadJson,
                "{}",
                null,
                now,
                now
        ));
        log.info("Saga {} started, type={}", sagaId, definition.sagaType());
        metrics.sagaStarted(definition.sagaType());

        SagaResult result = run(definition, sagaId, context, 0, new LinkedHashMap<>());
        Duration elapsed = Duration.between(now, Instant.now());
        recordSagaOutcome(definition.sagaType(), result, elapsed);
        return result;
    }

    private void recordSagaOutcome(String sagaType, SagaResult result, Duration elapsed) {
        switch (result.status()) {
            case COMPLETED -> metrics.sagaCompleted(sagaType, elapsed);
            case COMPENSATED -> metrics.sagaCompensated(sagaType, elapsed);
            case FAILED -> metrics.sagaFailed(sagaType);
            default -> {
                // RUNNING/COMPENSATING shouldn't be returned by start(); nothing to record.
            }
        }
    }

    /**
     * Resume a previously started saga from its persisted current_step. Used by
     * {@link SagaRecoveryService} on application boot.
     */
    public <C> SagaResult resume(SagaDefinition<C> definition, SagaStateRecord record) {
        C context = deserializeContext(record.payloadJson(), definition.contextType());
        Map<String, String> stepResults = deserializeStepResults(record.stepResultsJson());
        log.info("Resuming saga {} type={} at step={} status={}",
                record.sagaId(), record.sagaType(), record.currentStep(), record.status());

        if (record.status() == SagaStatus.COMPENSATING) {
            return compensate(definition, record.sagaId(), context, record.currentStep() - 1, stepResults,
                    record.lastError());
        }
        return run(definition, record.sagaId(), context, record.currentStep(), stepResults);
    }

    private <C> SagaResult run(SagaDefinition<C> definition, UUID sagaId, C context,
                               int startStep, Map<String, String> stepResults) {
        List<SagaStep<C, ?>> steps = definition.steps();

        for (int i = startStep; i < steps.size(); i++) {
            @SuppressWarnings("unchecked")
            SagaStep<C, Object> step = (SagaStep<C, Object>) steps.get(i);
            try {
                Object result = stepExecutor.execute(step, context);
                stepResults.put(step.name(), serialize(result));
                int nextStep = i + 1;
                SagaStatus nextStatus = (nextStep == steps.size()) ? SagaStatus.COMPLETED : SagaStatus.RUNNING;
                sagaStateRepository.update(sagaId, nextStep, nextStatus, serialize(stepResults), null);
                log.debug("Saga {} step {} ({}) succeeded", sagaId, i, step.name());
            } catch (RuntimeException ex) {
                log.warn("Saga {} step {} ({}) failed: {}", sagaId, i, step.name(), ex.getMessage());
                sagaStateRepository.update(sagaId, i, SagaStatus.COMPENSATING,
                        serialize(stepResults), ex.getMessage());
                return compensate(definition, sagaId, context, i - 1, stepResults, ex.getMessage());
            }
        }

        log.info("Saga {} completed", sagaId);
        return SagaResult.completed(sagaId);
    }

    private <C> SagaResult compensate(SagaDefinition<C> definition, UUID sagaId, C context,
                                      int fromStep, Map<String, String> stepResults, String error) {
        List<SagaStep<C, ?>> steps = definition.steps();

        for (int i = fromStep; i >= 0; i--) {
            @SuppressWarnings("unchecked")
            SagaStep<C, Object> step = (SagaStep<C, Object>) steps.get(i);
            String resultJson = stepResults.get(step.name());
            if (resultJson == null) continue;
            try {
                Object result = objectMapper.readValue(resultJson, step.resultType());
                step.compensate(context, result);
                log.debug("Saga {} compensated step {} ({})", sagaId, i, step.name());
            } catch (Exception ex) {
                log.error("Saga {} compensation failed at step {} ({}): {}",
                        sagaId, i, step.name(), ex.getMessage(), ex);
                sagaStateRepository.update(sagaId, i, SagaStatus.FAILED,
                        serialize(stepResults), error + "; compensation failed: " + ex.getMessage());
                return SagaResult.failed(sagaId, error);
            }
        }

        sagaStateRepository.update(sagaId, 0, SagaStatus.COMPENSATED, serialize(stepResults), error);
        log.info("Saga {} compensated", sagaId);
        return SagaResult.compensated(sagaId, error);
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize saga value", e);
        }
    }

    private <C> C deserializeContext(String json, Class<C> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize saga context", e);
        }
    }

    private Map<String, String> deserializeStepResults(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize step results", e);
        }
    }
}
