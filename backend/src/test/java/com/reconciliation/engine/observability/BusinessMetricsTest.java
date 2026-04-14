package com.reconciliation.engine.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the Prometheus meter names that operators will build dashboards and alerts
 * against. Renaming these is a breaking change and should fail this test loudly so
 * it is a conscious decision.
 */
class BusinessMetricsTest {

    private MeterRegistry registry;
    private BusinessMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new BusinessMetrics(registry);
    }

    @Test
    void commandCountersIncrement() {
        metrics.accountOpened();
        metrics.depositAccepted();
        metrics.depositAccepted();
        metrics.withdrawalAccepted();

        assertThat(registry.counter("recon_accounts_opened_total").count()).isEqualTo(1.0);
        assertThat(registry.counter("recon_deposits_total").count()).isEqualTo(2.0);
        assertThat(registry.counter("recon_withdrawals_total").count()).isEqualTo(1.0);
    }

    @Test
    void sagaLifecycleRecordsTypeAndDuration() {
        metrics.sagaStarted("TRANSFER");
        metrics.sagaCompleted("TRANSFER", Duration.ofMillis(42));
        metrics.sagaCompensated("TRANSFER", Duration.ofMillis(18));
        metrics.sagaFailed("TRANSFER");

        assertThat(registry.counter("recon_sagas_started_total").count()).isEqualTo(1.0);
        assertThat(registry.counter("recon_sagas_completed_total").count()).isEqualTo(1.0);
        assertThat(registry.counter("recon_sagas_compensated_total").count()).isEqualTo(1.0);
        assertThat(registry.counter("recon_sagas_failed_total").count()).isEqualTo(1.0);

        assertThat(registry.counter("recon_sagas_started_by_type_total", "type", "TRANSFER").count())
                .isEqualTo(1.0);

        assertThat(registry.timer("recon_saga_duration_seconds").count()).isEqualTo(2L);
    }

    @Test
    void reconciliationMetricsRecordCountsAndDuration() {
        metrics.reconciliationStarted();
        metrics.reconciliationCompleted(10, 3, Duration.ofMillis(250));

        assertThat(registry.counter("recon_reconciliation_runs_total").count()).isEqualTo(1.0);
        assertThat(registry.counter("recon_reconciliation_matched_total").count()).isEqualTo(10.0);
        assertThat(registry.counter("recon_reconciliation_discrepancies_total").count()).isEqualTo(3.0);
        assertThat(registry.timer("recon_reconciliation_duration_seconds").count()).isEqualTo(1L);
    }
}
