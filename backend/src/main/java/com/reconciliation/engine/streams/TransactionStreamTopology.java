package com.reconciliation.engine.streams;

import com.reconciliation.engine.eventsourcing.EventSerializer;
import com.reconciliation.engine.messaging.KafkaTopicConfig;
import com.reconciliation.engine.outbox.OutboxPollingPublisher;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.state.Stores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Kafka Streams topology:
 *   - Reads transaction-events
 *   - Builds a running balance KTable per account (state store: running-balances)
 *   - Counts transactions per 5-minute tumbling window per account
 *   - Emits anomalies (>10 txns/window) to anomaly-alerts topic
 */
@Configuration
@ConditionalOnBean(StreamsBuilderFactoryBean.class)
public class TransactionStreamTopology {

    public static final String RUNNING_BALANCE_STORE = "running-balances";
    private static final int ANOMALY_THRESHOLD = 10;
    private static final Duration WINDOW_SIZE = Duration.ofMinutes(5);

    private static final Logger log = LoggerFactory.getLogger(TransactionStreamTopology.class);

    private final EventSerializer eventSerializer;

    public TransactionStreamTopology(EventSerializer eventSerializer,
                                     StreamsBuilder streamsBuilder) {
        this.eventSerializer = eventSerializer;
        build(streamsBuilder);
    }

    void build(StreamsBuilder builder) {
        // Source: aggregateId -> raw event JSON
        var rawEvents = builder.stream(
                KafkaTopicConfig.TRANSACTION_EVENTS_TOPIC,
                Consumed.with(Serdes.String(), Serdes.String())
        );

        // Transform raw events into deltas using the event_type header.
        // We use process() with header access via the Processor API in a small wrapper.
        var deltaStream = rawEvents
                .filter((key, value) -> key != null && value != null)
                .mapValues((readOnlyKey, value) -> value) // placeholder; real parsing below uses processor
                .transformValues(() -> new HeaderAwareDeltaTransformer(eventSerializer))
                .filter((key, delta) -> delta != null);

        // Branch 1: running balance KTable, materialized to state store
        deltaStream
                .groupByKey(Grouped.with(Serdes.String(), new TransactionDeltaSerde()))
                .aggregate(
                        () -> "0",
                        (accountId, delta, current) -> new BigDecimal(current).add(delta.delta()).toPlainString(),
                        Materialized.<String, String>as(Stores.persistentKeyValueStore(RUNNING_BALANCE_STORE))
                                .withKeySerde(Serdes.String())
                                .withValueSerde(Serdes.String())
                );

        // Branch 2: transaction counts per 5-minute window
        var windowedCounts = deltaStream
                .groupByKey(Grouped.with(Serdes.String(), new TransactionDeltaSerde()))
                .windowedBy(TimeWindows.ofSizeWithNoGrace(WINDOW_SIZE))
                .count();

        // Anomaly detection: count > threshold → emit to anomaly-alerts
        windowedCounts
                .toStream()
                .filter((windowedKey, count) -> count != null && count > ANOMALY_THRESHOLD)
                .map((windowedKey, count) -> {
                    String accountId = windowedKey.key();
                    String alert = String.format(
                            "{\"accountId\":\"%s\",\"windowStart\":%d,\"windowEnd\":%d,\"count\":%d}",
                            accountId,
                            windowedKey.window().start(),
                            windowedKey.window().end(),
                            count
                    );
                    log.warn("Anomaly detected for account {}: {} transactions in window", accountId, count);
                    return new KeyValue<>(accountId, alert);
                })
                .to(KafkaTopicConfig.ANOMALY_ALERTS_TOPIC, Produced.with(Serdes.String(), Serdes.String()));
    }

    /**
     * Reads the event_type from the message header (set by OutboxPollingPublisher) and converts
     * the JSON payload into a TransactionDelta.
     */
    static final class HeaderAwareDeltaTransformer
            implements org.apache.kafka.streams.kstream.ValueTransformerWithKey<String, String, TransactionDelta> {

        private static final Logger TX_LOG = LoggerFactory.getLogger(HeaderAwareDeltaTransformer.class);
        private final EventSerializer eventSerializer;
        private org.apache.kafka.streams.processor.ProcessorContext context;

        HeaderAwareDeltaTransformer(EventSerializer eventSerializer) {
            this.eventSerializer = eventSerializer;
        }

        @Override
        public void init(org.apache.kafka.streams.processor.ProcessorContext context) {
            this.context = context;
        }

        @Override
        public TransactionDelta transform(String accountId, String value) {
            var header = context.headers().lastHeader(OutboxPollingPublisher.HEADER_EVENT_TYPE);
            if (header == null) return null;
            String eventType = new String(header.value(), StandardCharsets.UTF_8);
            try {
                var event = eventSerializer.deserialize(value, eventType);
                return TransactionDeltaExtractor.extract(event);
            } catch (Exception e) {
                TX_LOG.error("Failed to deserialize event of type {}", eventType, e);
                return null;
            }
        }

        @Override
        public void close() {}
    }
}
