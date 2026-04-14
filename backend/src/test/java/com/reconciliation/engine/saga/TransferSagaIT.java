package com.reconciliation.engine.saga;

import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.domain.model.AccountRepository;
import com.reconciliation.engine.saga.transfer.TransferSagaContext;
import com.reconciliation.engine.saga.transfer.TransferSagaDefinition;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end saga test against a real Postgres. Verifies:
 *   1. Happy-path transfer commits debit + credit on both aggregates
 *   2. Compensation reverses the debit when the credit step fails
 *   3. Saga state row reaches a terminal status (COMPLETED or COMPENSATED)
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@Import(TransferSagaIT.PostgresOnlyConfig.class)
class TransferSagaIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresContainer() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired private SagaOrchestrator orchestrator;
    @Autowired private TransferSagaDefinition transferSaga;
    @Autowired private AccountRepository accountRepository;
    @Autowired private SagaStateRepository sagaStateRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM saga_state");
        jdbcTemplate.update("DELETE FROM outbox");
        jdbcTemplate.update("DELETE FROM event_store");
        jdbcTemplate.update("DELETE FROM snapshots");
    }

    @Test
    void happyPathTransferDebitsSourceAndCreditsTarget() {
        // Open both accounts and fund the source
        Account source = Account.open("u1", "Alice", "USD");
        source.deposit(new BigDecimal("1000.00"), "seed", "seed-1");
        accountRepository.save(source);

        Account target = Account.open("u2", "Bob", "USD");
        accountRepository.save(target);

        var ctx = new TransferSagaContext(
                UUID.randomUUID().toString(),
                source.getAccountId().value(),
                target.getAccountId().value(),
                new BigDecimal("250.00"),
                "test-transfer"
        );

        SagaResult result = orchestrator.start(transferSaga, ctx);

        assertThat(result.succeeded()).isTrue();
        assertThat(result.status()).isEqualTo(SagaStatus.COMPLETED);

        Account reloadedSource = accountRepository.getById(source.getAccountId().value());
        Account reloadedTarget = accountRepository.getById(target.getAccountId().value());
        assertThat(reloadedSource.getBalance().amount()).isEqualByComparingTo("750.00");
        assertThat(reloadedTarget.getBalance().amount()).isEqualByComparingTo("250.00");

        // Saga row should be COMPLETED
        var sagaRecord = sagaStateRepository.findById(result.sagaId()).orElseThrow();
        assertThat(sagaRecord.status()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(sagaRecord.currentStep()).isEqualTo(3);
    }

    @Test
    void insufficientFundsTriggersCompensationAndLeavesSourceUnchanged() {
        Account source = Account.open("u1", "Alice", "USD");
        source.deposit(new BigDecimal("100.00"), "seed", "seed-1");
        accountRepository.save(source);

        Account target = Account.open("u2", "Bob", "USD");
        accountRepository.save(target);

        // Amount exceeds source balance — DebitStep itself will throw
        var ctx = new TransferSagaContext(
                UUID.randomUUID().toString(),
                source.getAccountId().value(),
                target.getAccountId().value(),
                new BigDecimal("500.00"),
                "overdraft-attempt"
        );

        SagaResult result = orchestrator.start(transferSaga, ctx);

        assertThat(result.succeeded()).isFalse();
        // Debit failed before any state changed → no compensation actually needed,
        // but the saga should still reach a terminal compensated state
        assertThat(result.status()).isEqualTo(SagaStatus.COMPENSATED);

        // Source balance untouched
        Account reloadedSource = accountRepository.getById(source.getAccountId().value());
        assertThat(reloadedSource.getBalance().amount()).isEqualByComparingTo("100.00");
    }

    @Test
    void compensationReversesDebitWhenCreditStepFails() {
        // Source funded; target intentionally NOT created so CreditStep throws on getById
        Account source = Account.open("u1", "Alice", "USD");
        source.deposit(new BigDecimal("1000.00"), "seed", "seed-1");
        accountRepository.save(source);

        var ctx = new TransferSagaContext(
                UUID.randomUUID().toString(),
                source.getAccountId().value(),
                "non-existent-target-account",
                new BigDecimal("300.00"),
                "broken-transfer"
        );

        SagaResult result = orchestrator.start(transferSaga, ctx);

        assertThat(result.succeeded()).isFalse();
        assertThat(result.status()).isEqualTo(SagaStatus.COMPENSATED);

        // After compensation, source balance must be restored
        Account reloadedSource = accountRepository.getById(source.getAccountId().value());
        assertThat(reloadedSource.getBalance().amount())
                .as("compensation should restore the debited amount on the source account")
                .isEqualByComparingTo("1000.00");

        var sagaRecord = sagaStateRepository.findById(result.sagaId()).orElseThrow();
        assertThat(sagaRecord.status()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(sagaRecord.lastError()).isNotNull();
    }
}
