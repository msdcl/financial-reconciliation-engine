package com.reconciliation.engine.streams;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serializer;

/**
 * JSON serde for TransactionDelta records used inside the stream topology.
 */
public class TransactionDeltaSerde implements Serde<TransactionDelta> {

    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    @Override
    public Serializer<TransactionDelta> serializer() {
        return (topic, data) -> {
            if (data == null) return null;
            try {
                return MAPPER.writeValueAsBytes(data);
            } catch (Exception e) {
                throw new SerializationException("Failed to serialize TransactionDelta", e);
            }
        };
    }

    @Override
    public Deserializer<TransactionDelta> deserializer() {
        return (topic, bytes) -> {
            if (bytes == null) return null;
            try {
                return MAPPER.readValue(bytes, TransactionDelta.class);
            } catch (Exception e) {
                throw new SerializationException("Failed to deserialize TransactionDelta", e);
            }
        };
    }
}
