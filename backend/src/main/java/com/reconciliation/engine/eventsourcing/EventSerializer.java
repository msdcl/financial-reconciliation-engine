package com.reconciliation.engine.eventsourcing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reconciliation.engine.domain.event.*;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class EventSerializer {

    private final ObjectMapper objectMapper;

    private static final Map<String, Class<? extends DomainEvent>> EVENT_TYPE_MAP = Map.of(
            "AccountOpened", AccountOpenedEvent.class,
            "MoneyDeposited", MoneyDepositedEvent.class,
            "MoneyWithdrawn", MoneyWithdrawnEvent.class,
            "TransferInitiated", TransferInitiatedEvent.class,
            "TransferCompleted", TransferCompletedEvent.class,
            "TransferFailed", TransferFailedEvent.class
    );

    private static final Map<Class<? extends DomainEvent>, String> REVERSE_MAP;

    static {
        var builder = new java.util.HashMap<Class<? extends DomainEvent>, String>();
        EVENT_TYPE_MAP.forEach((name, clazz) -> builder.put(clazz, name));
        REVERSE_MAP = Map.copyOf(builder);
    }

    public EventSerializer() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public String serialize(DomainEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize event: " + event, e);
        }
    }

    public DomainEvent deserialize(String json, String eventType) {
        Class<? extends DomainEvent> clazz = EVENT_TYPE_MAP.get(eventType);
        if (clazz == null) {
            throw new IllegalArgumentException("Unknown event type: " + eventType);
        }
        try {
            return objectMapper.readValue(json, clazz);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to deserialize event type %s: %s".formatted(eventType, json), e);
        }
    }

    public String eventTypeName(DomainEvent event) {
        String name = REVERSE_MAP.get(event.getClass());
        if (name == null) {
            throw new IllegalArgumentException("Unknown event class: " + event.getClass().getName());
        }
        return name;
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }
}
