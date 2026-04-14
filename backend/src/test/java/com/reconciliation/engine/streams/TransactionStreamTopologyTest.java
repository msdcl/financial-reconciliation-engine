package com.reconciliation.engine.streams;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.event.MoneyWithdrawnEvent;
import com.reconciliation.engine.eventsourcing.EventSerializer;
import com.reconciliation.engine.messaging.KafkaTopicConfig;
import com.reconciliation.engine.outbox.OutboxPollingPublisher;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.test.TestRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionStreamTopologyTest {

    private TopologyTestDriver driver;
    private TestInputTopic<String, String> inputTopic;
    private TestOutputTopic<String, String> anomalyTopic;
    private KeyValueStore<String, String> balanceStore;
    private EventSerializer eventSerializer;

    @BeforeEach
    void setUp() {
        eventSerializer = new EventSerializer();
        StreamsBuilder builder = new StreamsBuilder();
        TransactionStreamTopology topology = new TransactionStreamTopology(eventSerializer, builder);

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "topology-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.String().getClass().getName());
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.String().getClass().getName());

        driver = new TopologyTestDriver(builder.build(), props);

        inputTopic = driver.createInputTopic(
                KafkaTopicConfig.TRANSACTION_EVENTS_TOPIC,
                new StringSerializer(),
                new StringSerializer()
        );
        anomalyTopic = driver.createOutputTopic(
                KafkaTopicConfig.ANOMALY_ALERTS_TOPIC,
                new StringDeserializer(),
                new StringDeserializer()
        );
        balanceStore = driver.getKeyValueStore(TransactionStreamTopology.RUNNING_BALANCE_STORE);
    }

    @AfterEach
    void tearDown() {
        if (driver != null) driver.close();
    }

    @Test
    void shouldComputeRunningBalanceFromDepositsAndWithdrawals() {
        String accountId = UUID.randomUUID().toString();
        sendEvent(accountId, "AccountOpened", new AccountOpenedEvent(accountId, "u1", "Alice", "USD", Instant.now()));
        sendEvent(accountId, "MoneyDeposited", new MoneyDepositedEvent(accountId, BigDecimal.valueOf(1000), "USD", "Initial", "k1", Instant.now()));
        sendEvent(accountId, "MoneyWithdrawn", new MoneyWithdrawnEvent(accountId, BigDecimal.valueOf(250), "USD", "Bills", "k2", Instant.now()));
        sendEvent(accountId, "MoneyDeposited", new MoneyDepositedEvent(accountId, BigDecimal.valueOf(50), "USD", "Refund", "k3", Instant.now()));

        String balance = balanceStore.get(accountId);
        assertThat(new BigDecimal(balance)).isEqualByComparingTo("800");
    }

    @Test
    void shouldNotChangeBalanceForAccountOpenedAlone() {
        String accountId = UUID.randomUUID().toString();
        sendEvent(accountId, "AccountOpened", new AccountOpenedEvent(accountId, "u1", "Bob", "USD", Instant.now()));

        String balance = balanceStore.get(accountId);
        assertThat(new BigDecimal(balance)).isEqualByComparingTo("0");
    }

    @Test
    void shouldEmitAnomalyAlertWhenWindowExceedsThreshold() {
        String accountId = UUID.randomUUID().toString();
        Instant base = Instant.parse("2026-01-01T10:00:00Z");

        // 11 deposits within the same 5-minute window
        sendEventAt(accountId, "AccountOpened",
                new AccountOpenedEvent(accountId, "u1", "Alice", "USD", base), base);
        for (int i = 0; i < 11; i++) {
            Instant t = base.plusSeconds(i);
            sendEventAt(accountId, "MoneyDeposited",
                    new MoneyDepositedEvent(accountId, BigDecimal.ONE, "USD", "rapid-" + i, "k" + i, t), t);
        }
        // Force window close by sending a marker far in the future
        Instant later = base.plusSeconds(7 * 60);
        sendEventAt(accountId, "MoneyDeposited",
                new MoneyDepositedEvent(accountId, BigDecimal.ONE, "USD", "later", "k-late", later), later);

        List<TestRecord<String, String>> alerts = anomalyTopic.readRecordsToList();
        assertThat(alerts).isNotEmpty();
        assertThat(alerts.get(alerts.size() - 1).value()).contains(accountId);
        assertThat(alerts.get(alerts.size() - 1).value()).contains("\"count\":");
    }

    @Test
    void shouldNotEmitAnomalyForLowVolume() {
        String accountId = UUID.randomUUID().toString();
        Instant base = Instant.parse("2026-01-01T10:00:00Z");

        sendEventAt(accountId, "AccountOpened",
                new AccountOpenedEvent(accountId, "u1", "Alice", "USD", base), base);
        for (int i = 0; i < 5; i++) {
            Instant t = base.plusSeconds(i);
            sendEventAt(accountId, "MoneyDeposited",
                    new MoneyDepositedEvent(accountId, BigDecimal.ONE, "USD", "d" + i, "k" + i, t), t);
        }

        List<TestRecord<String, String>> alerts = anomalyTopic.readRecordsToList();
        assertThat(alerts).isEmpty();
    }

    private void sendEvent(String key, String eventType, Object event) {
        sendEventAt(key, eventType, event, Instant.now());
    }

    private void sendEventAt(String key, String eventType, Object event, Instant timestamp) {
        String payload = eventSerializer.serialize((com.reconciliation.engine.domain.event.DomainEvent) event);
        TestRecord<String, String> record = new TestRecord<>(key, payload, timestamp);
        record.headers().add(new RecordHeader(
                OutboxPollingPublisher.HEADER_EVENT_TYPE, eventType.getBytes(StandardCharsets.UTF_8)));
        inputTopic.pipeInput(record);
    }
}
