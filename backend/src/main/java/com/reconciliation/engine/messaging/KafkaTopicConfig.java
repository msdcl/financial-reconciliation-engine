package com.reconciliation.engine.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

@Configuration
@ConditionalOnBean(KafkaAdmin.class)
public class KafkaTopicConfig {

    public static final String TRANSACTION_EVENTS_TOPIC = "transaction-events";
    public static final String RECONCILIATION_EVENTS_TOPIC = "reconciliation-events";
    public static final String SAGA_EVENTS_TOPIC = "saga-events";
    public static final String ANOMALY_ALERTS_TOPIC = "anomaly-alerts";

    @Bean
    NewTopic transactionEventsTopic() {
        return TopicBuilder.name(TRANSACTION_EVENTS_TOPIC).partitions(6).replicas(1).build();
    }

    @Bean
    NewTopic reconciliationEventsTopic() {
        return TopicBuilder.name(RECONCILIATION_EVENTS_TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic sagaEventsTopic() {
        return TopicBuilder.name(SAGA_EVENTS_TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic anomalyAlertsTopic() {
        return TopicBuilder.name(ANOMALY_ALERTS_TOPIC).partitions(3).replicas(1).build();
    }
}
