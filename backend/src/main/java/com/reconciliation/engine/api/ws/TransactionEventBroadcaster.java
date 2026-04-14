package com.reconciliation.engine.api.ws;

import com.reconciliation.engine.messaging.KafkaTopicConfig;
import com.reconciliation.engine.outbox.OutboxPollingPublisher;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Consumes {@code transaction-events} from Kafka and fans them out to STOMP
 * subscribers on {@code /topic/transactions}. Disabled when Kafka is not configured
 * so the unit-test slice (no brokers) stays clean.
 */
@Component
@ConditionalOnBean(KafkaTemplate.class)
public class TransactionEventBroadcaster {

    public static final String DESTINATION = "/topic/transactions";
    private static final Logger log = LoggerFactory.getLogger(TransactionEventBroadcaster.class);

    private final SimpMessagingTemplate messagingTemplate;

    public TransactionEventBroadcaster(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @KafkaListener(
            topics = KafkaTopicConfig.TRANSACTION_EVENTS_TOPIC,
            groupId = "${spring.kafka.consumer.group-id}-ws"
    )
    public void onEvent(ConsumerRecord<String, String> record) {
        Map<String, Object> message = new HashMap<>();
        message.put("aggregateId", record.key());
        message.put("eventType", headerValue(record, OutboxPollingPublisher.HEADER_EVENT_TYPE));
        message.put("version", headerValue(record, OutboxPollingPublisher.HEADER_VERSION));
        message.put("payload", record.value());
        message.put("timestamp", record.timestamp());
        try {
            messagingTemplate.convertAndSend(DESTINATION, message);
        } catch (RuntimeException ex) {
            log.warn("Failed to broadcast transaction event to WS: {}", ex.getMessage());
        }
    }

    private String headerValue(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
