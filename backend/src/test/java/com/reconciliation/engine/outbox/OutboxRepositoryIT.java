package com.reconciliation.engine.outbox;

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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=" +
                "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration," +
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"
})
@Import(OutboxRepositoryIT.PostgresOnlyConfig.class)
class OutboxRepositoryIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnlyConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresContainer() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
        }
    }

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM outbox");
    }

    @Test
    void shouldAppendAndFetchUnpublishedRecords() {
        outboxRepository.append("acc-1", "Account", "AccountOpened",
                "{\"aggregateId\":\"acc-1\"}", 1L);
        outboxRepository.append("acc-1", "Account", "MoneyDeposited",
                "{\"aggregateId\":\"acc-1\",\"amount\":100}", 2L);
        outboxRepository.append("acc-2", "Account", "AccountOpened",
                "{\"aggregateId\":\"acc-2\"}", 1L);

        List<OutboxRecord> records = outboxRepository.fetchUnpublished(10);
        assertThat(records).hasSize(3);
        assertThat(records).extracting(OutboxRecord::eventType)
                .containsExactly("AccountOpened", "MoneyDeposited", "AccountOpened");
        assertThat(records).allMatch(r -> !r.published());
    }

    @Test
    void shouldMarkRecordsPublished() {
        outboxRepository.append("acc-1", "Account", "AccountOpened", "{}", 1L);
        outboxRepository.append("acc-1", "Account", "MoneyDeposited", "{}", 2L);
        outboxRepository.append("acc-1", "Account", "MoneyWithdrawn", "{}", 3L);

        List<OutboxRecord> records = outboxRepository.fetchUnpublished(10);
        assertThat(records).hasSize(3);
        assertThat(outboxRepository.countUnpublished()).isEqualTo(3);

        outboxRepository.markPublished(List.of(records.get(0).id(), records.get(1).id()));

        assertThat(outboxRepository.countUnpublished()).isEqualTo(1);
        List<OutboxRecord> remaining = outboxRepository.fetchUnpublished(10);
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).eventType()).isEqualTo("MoneyWithdrawn");
    }

    @Test
    void shouldRespectBatchSize() {
        for (int i = 1; i <= 5; i++) {
            outboxRepository.append("acc-" + i, "Account", "AccountOpened", "{}", 1L);
        }
        List<OutboxRecord> batch = outboxRepository.fetchUnpublished(3);
        assertThat(batch).hasSize(3);
    }
}
