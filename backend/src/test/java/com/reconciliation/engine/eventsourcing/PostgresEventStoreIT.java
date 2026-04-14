package com.reconciliation.engine.eventsourcing;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.model.Account;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@Import(PostgresEventStoreIT.PostgresOnlyConfig.class)
class PostgresEventStoreIT {

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @org.springframework.context.annotation.Bean
        @org.springframework.boot.testcontainers.service.connection.ServiceConnection
        org.testcontainers.containers.PostgreSQLContainer<?> postgresContainer() {
            return new org.testcontainers.containers.PostgreSQLContainer<>(
                    org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired
    private PostgresEventStore eventStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM event_store");
    }

    @Test
    void shouldAppendAndLoadEvents() {
        var aggregateId = UUID.randomUUID().toString();
        var openEvent = new AccountOpenedEvent(aggregateId, "user-1", "Alice", "USD", Instant.now());
        var depositEvent = new MoneyDepositedEvent(
                aggregateId, BigDecimal.valueOf(500), "USD", "Initial", "key-1", Instant.now());

        eventStore.appendEvents(aggregateId, "Account", 0L, List.of(openEvent, depositEvent));

        var loaded = eventStore.loadEvents(aggregateId);
        assertThat(loaded).hasSize(2);
        assertThat(loaded.get(0).version()).isEqualTo(1L);
        assertThat(loaded.get(1).version()).isEqualTo(2L);
        assertThat(loaded.get(0).event()).isInstanceOf(AccountOpenedEvent.class);
        assertThat(loaded.get(1).event()).isInstanceOf(MoneyDepositedEvent.class);
    }

    @Test
    void shouldEnforceOptimisticLocking() {
        var aggregateId = UUID.randomUUID().toString();
        var event1 = new AccountOpenedEvent(aggregateId, "user-1", "Alice", "USD", Instant.now());
        eventStore.appendEvents(aggregateId, "Account", 0L, List.of(event1));

        var event2 = new MoneyDepositedEvent(
                aggregateId, BigDecimal.valueOf(100), "USD", "Init", "k1", Instant.now());

        // Trying to append at expectedVersion=0 again should conflict (current version is 1)
        assertThatThrownBy(() ->
                eventStore.appendEvents(aggregateId, "Account", 0L, List.of(event2)))
                .isInstanceOf(OptimisticLockingException.class);
    }

    @Test
    void shouldRehydrateAggregateFromEventStore() {
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(1000), "Init", "k1");
        account.withdraw(BigDecimal.valueOf(300), "Bills", "k2");

        var aggregateId = account.getAccountId().value();
        eventStore.appendEvents(aggregateId, "Account", 0L, account.getUncommittedEvents());

        var loadedEvents = eventStore.loadEvents(aggregateId);
        var rehydrated = new Account();
        rehydrated.rehydrate(loadedEvents.stream().map(EventEnvelope::event).toList());

        assertThat(rehydrated.getBalance().amount()).isEqualByComparingTo("700");
        assertThat(rehydrated.getOwnerName()).isEqualTo("Alice");
        assertThat(rehydrated.getVersion()).isEqualTo(3);
    }

    @Test
    void shouldLoadEventsAfterVersion() {
        var aggregateId = UUID.randomUUID().toString();
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(100), "d1", "k1");
        account.deposit(BigDecimal.valueOf(200), "d2", "k2");

        eventStore.appendEvents(aggregateId, "Account", 0L,
                account.getUncommittedEvents().stream()
                        .map(e -> e instanceof AccountOpenedEvent open
                                ? new AccountOpenedEvent(aggregateId, open.ownerId(), open.ownerName(), open.currency(), open.occurredAt())
                                : e instanceof MoneyDepositedEvent dep
                                    ? new MoneyDepositedEvent(aggregateId, dep.amount(), dep.currency(), dep.description(), dep.idempotencyKey(), dep.occurredAt())
                                    : e)
                        .toList());

        var afterFirst = eventStore.loadEvents(aggregateId, 1L);
        assertThat(afterFirst).hasSize(2);
        assertThat(afterFirst.get(0).version()).isEqualTo(2L);
    }
}
