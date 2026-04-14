package com.reconciliation.engine.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Business-level metrics exposed at {@code /actuator/prometheus}. These sit alongside the
 * auto-registered JVM/HTTP/DB metrics and tell the operator "what is this system doing"
 * rather than "how healthy is the JVM".
 *
 * <p>Naming follows the Prometheus guidelines: {@code recon_*} prefix, units in the suffix
 * ({@code _total}, {@code _seconds}), low cardinality tags.
 */
@Component
public class BusinessMetrics {

    private final MeterRegistry registry;

    // Account commands
    private final Counter accountsOpened;
    private final Counter depositsAccepted;
    private final Counter withdrawalsAccepted;

    // Sagas
    private final Counter sagasStarted;
    private final Counter sagasCompleted;
    private final Counter sagasCompensated;
    private final Counter sagasFailed;
    private final Timer sagaDuration;

    // Reconciliation
    private final Counter reconciliationRuns;
    private final Counter reconciliationMatched;
    private final Counter reconciliationDiscrepancies;
    private final Timer reconciliationDuration;

    public BusinessMetrics(MeterRegistry registry) {
        this.registry = registry;

        this.accountsOpened = Counter.builder("recon_accounts_opened_total")
                .description("Accounts opened via the command API")
                .register(registry);
        this.depositsAccepted = Counter.builder("recon_deposits_total")
                .description("Deposit commands accepted")
                .register(registry);
        this.withdrawalsAccepted = Counter.builder("recon_withdrawals_total")
                .description("Withdrawal commands accepted")
                .register(registry);

        this.sagasStarted = Counter.builder("recon_sagas_started_total")
                .description("Sagas started")
                .register(registry);
        this.sagasCompleted = Counter.builder("recon_sagas_completed_total")
                .description("Sagas that finished successfully")
                .register(registry);
        this.sagasCompensated = Counter.builder("recon_sagas_compensated_total")
                .description("Sagas rolled back via compensation")
                .register(registry);
        this.sagasFailed = Counter.builder("recon_sagas_failed_total")
                .description("Sagas that failed and could not fully compensate")
                .register(registry);
        this.sagaDuration = Timer.builder("recon_saga_duration_seconds")
                .description("Saga wall-clock duration")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);

        this.reconciliationRuns = Counter.builder("recon_reconciliation_runs_total")
                .description("Reconciliation runs started")
                .register(registry);
        this.reconciliationMatched = Counter.builder("recon_reconciliation_matched_total")
                .description("Internal transactions matched against external statements")
                .register(registry);
        this.reconciliationDiscrepancies = Counter.builder("recon_reconciliation_discrepancies_total")
                .description("Discrepancies created across all runs")
                .register(registry);
        this.reconciliationDuration = Timer.builder("recon_reconciliation_duration_seconds")
                .description("Reconciliation run wall-clock duration")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
    }

    // ---- Command-side ----
    public void accountOpened() {
        accountsOpened.increment();
    }

    public void depositAccepted() {
        depositsAccepted.increment();
    }

    public void withdrawalAccepted() {
        withdrawalsAccepted.increment();
    }

    // ---- Sagas ----
    public void sagaStarted(String sagaType) {
        sagasStarted.increment();
        registry.counter("recon_sagas_started_by_type_total", "type", sagaType).increment();
    }

    public void sagaCompleted(String sagaType, Duration duration) {
        sagasCompleted.increment();
        registry.counter("recon_sagas_completed_by_type_total", "type", sagaType).increment();
        sagaDuration.record(duration);
    }

    public void sagaCompensated(String sagaType, Duration duration) {
        sagasCompensated.increment();
        registry.counter("recon_sagas_compensated_by_type_total", "type", sagaType).increment();
        sagaDuration.record(duration);
    }

    public void sagaFailed(String sagaType) {
        sagasFailed.increment();
        registry.counter("recon_sagas_failed_by_type_total", "type", sagaType).increment();
    }

    // ---- Reconciliation ----
    public void reconciliationStarted() {
        reconciliationRuns.increment();
    }

    public void reconciliationCompleted(int matched, int discrepancies, Duration duration) {
        reconciliationMatched.increment(matched);
        reconciliationDiscrepancies.increment(discrepancies);
        reconciliationDuration.record(duration);
    }
}
