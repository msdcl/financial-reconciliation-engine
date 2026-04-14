package com.reconciliation.engine.readmodel;

import com.reconciliation.engine.domain.event.DomainEvent;
import com.reconciliation.engine.eventsourcing.EventSerializer;
import com.reconciliation.engine.messaging.KafkaTopicConfig;
import com.reconciliation.engine.outbox.OutboxPollingPublisher;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/**
 * Kafka listener that delegates to ReadModelProjector. Disabled when Kafka is not configured.
 */
@Component
@ConditionalOnBean(KafkaTemplate.class)
public class ReadModelProjectionConsumer {

    private static final Logger log = LoggerFactory.getLogger(ReadModelProjectionConsumer.class);

    private final EventSerializer eventSerializer;
    private final ReadModelProjector projector;
    private final RedisReadModelCache cache;

    public ReadModelProjectionConsumer(EventSerializer eventSerializer,
                                       ReadModelProjector projector,
                                       RedisReadModelCache cache) {
        this.eventSerializer = eventSerializer;
        this.projector = projector;
        this.cache = cache;
    }

    @KafkaListener(
            topics = KafkaTopicConfig.TRANSACTION_EVENTS_TOPIC,
            groupId = "${spring.kafka.consumer.group-id}-projection"
    )
    @Transactional
    public void onEvent(ConsumerRecord<String, String> record) {
        String eventType = headerValue(record, OutboxPollingPublisher.HEADER_EVENT_TYPE);
        String versionHeader = headerValue(record, OutboxPollingPublisher.HEADER_VERSION);
        if (eventType == null || versionHeader == null) {
            log.warn("Skipping record with missing headers: key={}", record.key());
            return;
        }
        long version = Long.parseLong(versionHeader);
        DomainEvent event = eventSerializer.deserialize(record.value(), eventType);
        projector.project(event, version);
        cache.invalidate(record.key());
    }

    private String headerValue(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
