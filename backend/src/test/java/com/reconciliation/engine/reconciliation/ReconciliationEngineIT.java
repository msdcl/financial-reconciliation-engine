package com.reconciliation.engine.reconciliation;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.readmodel.ReadModelProjector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end reconciliation test:
 *   1. Create internal transactions (account_balances + transaction_history)
 *   2. Insert external statements that mostly mirror them, with intentional defects
 *   3. Run reconciliation
 *   4. Assert correct discrepancies were classified
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@Import(ReconciliationEngineIT.PostgresOnlyConfig.class)
class ReconciliationEngineIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresContainer() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired private ReconciliationEngine engine;
    @Autowired private ReadModelProjector projector;
    @Autowired private ExternalStatementRepository externalStatementRepository;
    @Autowired private DiscrepancyRepository discrepancyRepository;
    @Autowired private ReconciliationRunRepository runRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM discrepancies");
        jdbcTemplate.update("DELETE FROM reconciliation_runs");
        jdbcTemplate.update("DELETE FROM external_statements");
        jdbcTemplate.update("DELETE FROM transaction_history");
        jdbcTemplate.update("DELETE FROM account_balances");
        jdbcTemplate.update("DELETE FROM outbox");
        jdbcTemplate.update("DELETE FROM event_store");
        jdbcTemplate.update("DELETE FROM snapshots");
    }

    @Test
    void perfectMatchProducesNoDiscrepancies() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        String accountId = seedAccountWithDeposit("Alice", new BigDecimal("500.00"), t);

        externalStatementRepository.insertIfAbsent(stmt(accountId,
                new BigDecimal("500.00"), t, "Deposit"));

        UUID runId = engine.reconcile(t.minusSeconds(60), t.plusSeconds(60));

        var run = runRepository.findById(runId).orElseThrow();
        assertThat(run.matchedCount()).isEqualTo(1);
        assertThat(run.discrepancyCount()).isZero();
        assertThat(discrepancyRepository.findByRun(runId)).isEmpty();
    }

    @Test
    void missingExternalStatementProducesMissingExternalDiscrepancy() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        String accountId = seedAccountWithDeposit("Bob", new BigDecimal("250.00"), t);
        // No external statement created

        UUID runId = engine.reconcile(t.minusSeconds(60), t.plusSeconds(60));

        List<Discrepancy> discrepancies = discrepancyRepository.findByRun(runId);
        assertThat(discrepancies).hasSize(1);
        assertThat(discrepancies.get(0).type()).isEqualTo(DiscrepancyType.MISSING_EXTERNAL);
        assertThat(discrepancies.get(0).accountId()).isEqualTo(accountId);
    }

    @Test
    void missingInternalTransactionProducesMissingInternalDiscrepancy() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        String accountId = seedAccountWithDeposit("Carol", new BigDecimal("100.00"), t);

        // Internal txn for 100, but bank reports BOTH the 100 AND a phantom 200
        externalStatementRepository.insertIfAbsent(stmt(accountId,
                new BigDecimal("100.00"), t, "Deposit"));
        externalStatementRepository.insertIfAbsent(stmt(accountId,
                new BigDecimal("200.00"), t, "Phantom charge"));

        UUID runId = engine.reconcile(t.minusSeconds(60), t.plusSeconds(60));

        List<Discrepancy> discrepancies = discrepancyRepository.findByRun(runId);
        assertThat(discrepancies).hasSize(1);
        assertThat(discrepancies.get(0).type()).isEqualTo(DiscrepancyType.MISSING_INTERNAL);
        assertThat(discrepancies.get(0).amountDiff()).isEqualByComparingTo("200.00");
    }

    @Test
    void duplicateStatementProducesDuplicateDiscrepancy() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        String accountId = seedAccountWithDeposit("Dave", new BigDecimal("75.00"), t);

        externalStatementRepository.insertIfAbsent(stmt(accountId,
                new BigDecimal("75.00"), t, "Deposit"));
        externalStatementRepository.insertIfAbsent(stmt(accountId,
                new BigDecimal("75.00"), t, "Deposit again"));

        UUID runId = engine.reconcile(t.minusSeconds(60), t.plusSeconds(60));

        List<Discrepancy> discrepancies = discrepancyRepository.findByRun(runId);
        assertThat(discrepancies).extracting(Discrepancy::type).contains(DiscrepancyType.DUPLICATE);
    }

    @Test
    void mixedScenarioClassifiesEachDefectCorrectly() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        String aliceId = seedAccountWithDeposit("Alice", new BigDecimal("100.00"), t);
        String bobId = seedAccountWithDeposit("Bob", new BigDecimal("200.00"), t);
        String carolId = seedAccountWithDeposit("Carol", new BigDecimal("300.00"), t);

        // Alice: matches exactly
        externalStatementRepository.insertIfAbsent(stmt(aliceId,
                new BigDecimal("100.00"), t, "Deposit"));
        // Bob: missing external statement entirely
        // Carol: external matches via tolerance (penny off)
        externalStatementRepository.insertIfAbsent(stmt(carolId,
                new BigDecimal("300.01"), t, "Deposit"));

        UUID runId = engine.reconcile(t.minusSeconds(60), t.plusSeconds(60));

        var run = runRepository.findById(runId).orElseThrow();
        assertThat(run.matchedCount()).isEqualTo(2); // Alice exact + Carol tolerance
        assertThat(run.discrepancyCount()).isEqualTo(1); // Bob missing_external

        List<Discrepancy> discrepancies = discrepancyRepository.findByRun(runId);
        assertThat(discrepancies).hasSize(1);
        assertThat(discrepancies.get(0).type()).isEqualTo(DiscrepancyType.MISSING_EXTERNAL);
        assertThat(discrepancies.get(0).accountId()).isEqualTo(bobId);
    }

    /**
     * Seeds account_balances + transaction_history directly via the projector. Bypasses the
     * event store because this test is about reconciliation logic, not the CQRS write path,
     * and we need deterministic timestamps on the transaction_history rows.
     */
    private String seedAccountWithDeposit(String name, BigDecimal amount, Instant occurredAt) {
        String accountId = UUID.randomUUID().toString();
        projector.project(new AccountOpenedEvent(accountId, "user-" + name, name, "USD", occurredAt), 1L);
        projector.project(new MoneyDepositedEvent(
                accountId, amount, "USD", "Deposit", "seed-" + UUID.randomUUID(), occurredAt), 2L);
        return accountId;
    }

    private ExternalStatement stmt(String accountRef, BigDecimal amount, Instant t, String desc) {
        return new ExternalStatement(
                UUID.randomUUID(), "TEST_BANK", accountRef, "ext-" + UUID.randomUUID(),
                amount, "USD", desc, t, false, null
        );
    }
}
