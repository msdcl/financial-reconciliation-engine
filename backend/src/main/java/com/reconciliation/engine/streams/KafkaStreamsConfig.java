package com.reconciliation.engine.streams;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Enables Kafka Streams auto-configuration. The application.yml provides the
 * application-id, processing.guarantee=exactly_once_v2, and serdes.
 * Gated on KafkaTemplate so it doesn't activate when Kafka auto-config is excluded (e.g., in unit tests).
 */
@Configuration
@EnableKafkaStreams
@ConditionalOnBean(KafkaTemplate.class)
public class KafkaStreamsConfig {
}
