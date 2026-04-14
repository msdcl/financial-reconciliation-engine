package com.reconciliation.engine.streams;

import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StoreQueryParameters;
import org.apache.kafka.streams.errors.InvalidStateStoreException;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Interactive query endpoint exposing the Kafka Streams running-balance state store.
 * Reads directly from the local instance's state store; in a multi-instance setup
 * this would proxy via metadata().
 */
@RestController
@RequestMapping("/api/streams")
@ConditionalOnBean(StreamsBuilderFactoryBean.class)
public class StreamsQueryController {

    private final StreamsBuilderFactoryBean streamsFactory;

    public StreamsQueryController(StreamsBuilderFactoryBean streamsFactory) {
        this.streamsFactory = streamsFactory;
    }

    @GetMapping("/balances/{accountId}")
    public ResponseEntity<Map<String, Object>> getBalance(@PathVariable String accountId) {
        KafkaStreams streams = streamsFactory.getKafkaStreams();
        if (streams == null || streams.state() != KafkaStreams.State.RUNNING) {
            return ResponseEntity.status(503).body(Map.of(
                    "error", "Kafka Streams not running",
                    "state", streams == null ? "NULL" : streams.state().name()
            ));
        }
        try {
            ReadOnlyKeyValueStore<String, String> store = streams.store(
                    StoreQueryParameters.fromNameAndType(
                            TransactionStreamTopology.RUNNING_BALANCE_STORE,
                            QueryableStoreTypes.keyValueStore()
                    )
            );
            String balance = store.get(accountId);
            if (balance == null) {
                return ResponseEntity.status(404).body(Map.of(
                        "accountId", accountId,
                        "error", "No balance recorded in stream state store"
                ));
            }
            return ResponseEntity.ok(Map.of(
                    "accountId", accountId,
                    "balance", balance,
                    "source", "kafka-streams-state-store"
            ));
        } catch (InvalidStateStoreException e) {
            return ResponseEntity.status(503).body(Map.of(
                    "error", "State store unavailable",
                    "message", e.getMessage()
            ));
        }
    }
}
