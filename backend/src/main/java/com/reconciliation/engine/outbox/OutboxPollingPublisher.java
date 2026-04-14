package com.reconciliation.engine.outbox;

import com.reconciliation.engine.messaging.KafkaTopicConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Polls the outbox table and publishes pending records to Kafka.
 * Runs every 100ms. Uses FOR UPDATE SKIP LOCKED so multiple instances can poll concurrently.
 * Publishes with the aggregate_id as the message key to preserve per-aggregate ordering.
 */
@Component
@ConditionalOnBean(KafkaTemplate.class)
public class OutboxPollingPublisher {

    public static final String HEADER_EVENT_TYPE = "event_type";
    public static final String HEADER_AGGREGATE_TYPE = "aggregate_type";
    public static final String HEADER_VERSION = "version";

    private static final Logger log = LoggerFactory.getLogger(OutboxPollingPublisher.class);
    private static final int BATCH_SIZE = 100;
    private static final long SEND_TIMEOUT_MS = 5000L;

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxPollingPublisher(OutboxRepository outboxRepository,
                                  KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelay = 100L)
    @Transactional
    public void publishPending() {
        List<OutboxRecord> records = outboxRepository.fetchUnpublished(BATCH_SIZE);
        if (records.isEmpty()) return;

        List<Long> publishedIds = new ArrayList<>(records.size());
        for (OutboxRecord record : records) {
            try {
                ProducerRecord<String, String> producerRecord = new ProducerRecord<>(
                        KafkaTopicConfig.TRANSACTION_EVENTS_TOPIC,
                        null,
                        record.aggregateId(),
                        record.payload()
                );
                producerRecord.headers().add(new RecordHeader(
                        HEADER_EVENT_TYPE, record.eventType().getBytes(StandardCharsets.UTF_8)));
                producerRecord.headers().add(new RecordHeader(
                        HEADER_AGGREGATE_TYPE, record.aggregateType().getBytes(StandardCharsets.UTF_8)));
                producerRecord.headers().add(new RecordHeader(
                        HEADER_VERSION, Long.toString(record.version()).getBytes(StandardCharsets.UTF_8)));

                CompletableFuture<SendResult<String, String>> future = kafkaTemplate.send(producerRecord);
                future.get(SEND_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                publishedIds.add(record.id());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("Outbox publish interrupted at id={}", record.id());
                break;
            } catch (ExecutionException | TimeoutException e) {
                log.error("Failed to publish outbox record id={}, will retry next poll", record.id(), e);
                break;
            }
        }

        outboxRepository.markPublished(publishedIds);
        if (!publishedIds.isEmpty()) {
            log.debug("Published {} outbox records", publishedIds.size());
        }
    }
}
