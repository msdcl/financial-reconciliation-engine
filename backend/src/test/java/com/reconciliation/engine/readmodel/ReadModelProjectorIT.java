package com.reconciliation.engine.readmodel;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.event.MoneyWithdrawnEvent;
import com.reconciliation.engine.domain.event.TransferInitiatedEvent;
import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.eventsourcing.EventEnvelope;
import com.reconciliation.engine.eventsourcing.PostgresEventStore;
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

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@Import(ReadModelProjectorIT.PostgresOnlyConfig.class)
class ReadModelProjectorIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresContainer() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired
    private ReadModelProjector projector;

    @Autowired
    private AccountBalanceRepository accountBalanceRepository;

    @Autowired
    private TransactionHistoryRepository transactionHistoryRepository;

    @Autowired
    private PostgresEventStore eventStore;

    @Autowired
    private ProjectionRebuilder projectionRebuilder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM transaction_history");
        jdbcTemplate.update("DELETE FROM account_balances");
        jdbcTemplate.update("DELETE FROM outbox");
        jdbcTemplate.update("DELETE FROM event_store");
    }

    @Test
    void shouldProjectAccountOpenedAndDeposit() {
        String accountId = UUID.randomUUID().toString();
        projector.project(new AccountOpenedEvent(accountId, "user-1", "Alice", "USD", Instant.now()), 1L);
        projector.project(new MoneyDepositedEvent(accountId, BigDecimal.valueOf(500), "USD", "Initial", "k1", Instant.now()), 2L);

        var balance = accountBalanceRepository.findById(accountId).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("500");
        assertThat(balance.lastEventVersion()).isEqualTo(2L);
        assertThat(balance.ownerName()).isEqualTo("Alice");

        var history = transactionHistoryRepository.findByAccount(accountId, 10, 0);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).transactionType()).isEqualTo("DEPOSIT");
        assertThat(history.get(0).runningBalance()).isEqualByComparingTo("500");
    }

    @Test
    void shouldProjectMultipleTransactionsWithRunningBalance() {
        String accountId = UUID.randomUUID().toString();
        projector.project(new AccountOpenedEvent(accountId, "user-1", "Alice", "USD", Instant.now()), 1L);
        projector.project(new MoneyDepositedEvent(accountId, BigDecimal.valueOf(1000), "USD", "Pay", "k1", Instant.now()), 2L);
        projector.project(new MoneyWithdrawnEvent(accountId, BigDecimal.valueOf(300), "USD", "Bills", "k2", Instant.now()), 3L);
        projector.project(new MoneyDepositedEvent(accountId, BigDecimal.valueOf(50), "USD", "Refund", "k3", Instant.now()), 4L);

        var balance = accountBalanceRepository.findById(accountId).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("750");
        assertThat(balance.lastEventVersion()).isEqualTo(4L);

        var history = transactionHistoryRepository.findByAccount(accountId, 10, 0);
        assertThat(history).hasSize(3);
    }

    @Test
    void shouldBeIdempotentForReplayedEvents() {
        String accountId = UUID.randomUUID().toString();
        var openEvent = new AccountOpenedEvent(accountId, "user-1", "Alice", "USD", Instant.now());
        var depositEvent = new MoneyDepositedEvent(accountId, BigDecimal.valueOf(100), "USD", "d", "k1", Instant.now());

        projector.project(openEvent, 1L);
        projector.project(depositEvent, 2L);
        // Replay the same events
        projector.project(depositEvent, 2L);

        var balance = accountBalanceRepository.findById(accountId).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("100");
        assertThat(transactionHistoryRepository.findByAccount(accountId, 10, 0)).hasSize(1);
    }

    @Test
    void shouldRebuildProjectionsFromEventStore() {
        // Persist events directly into the event store (which also writes to outbox)
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(500), "Initial", "k1");
        account.withdraw(BigDecimal.valueOf(150), "Coffee", "k2");

        String aggregateId = account.getAccountId().value();
        eventStore.appendEvents(aggregateId, "Account", 0L, account.getUncommittedEvents());

        // Wipe read models and rebuild
        accountBalanceRepository.deleteAll();
        transactionHistoryRepository.deleteAll();
        var summary = projectionRebuilder.rebuildAll();

        assertThat(summary.eventsProcessed()).isEqualTo(3L);
        var balance = accountBalanceRepository.findById(aggregateId).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("350");
        assertThat(transactionHistoryRepository.findByAccount(aggregateId, 10, 0)).hasSize(2);
    }

    @Test
    void shouldProjectTransferInitiated() {
        String accountId = UUID.randomUUID().toString();
        projector.project(new AccountOpenedEvent(accountId, "user-1", "Alice", "USD", Instant.now()), 1L);
        projector.project(new MoneyDepositedEvent(accountId, BigDecimal.valueOf(1000), "USD", "Pay", "k1", Instant.now()), 2L);
        projector.project(new TransferInitiatedEvent(accountId, "acc-target", BigDecimal.valueOf(200), "USD", "tx-1", Instant.now()), 3L);

        var balance = accountBalanceRepository.findById(accountId).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("800");
        var history = transactionHistoryRepository.findByAccount(accountId, 10, 0);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).transactionType()).isEqualTo("TRANSFER_DEBIT");
    }
}
