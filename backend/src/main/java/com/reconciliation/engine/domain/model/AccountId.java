package com.reconciliation.engine.domain.model;

import java.util.Objects;
import java.util.UUID;

public record AccountId(String value) {

    public AccountId {
        Objects.requireNonNull(value, "AccountId must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException("AccountId must not be blank");
        }
    }

    public static AccountId generate() {
        return new AccountId(UUID.randomUUID().toString());
    }

    public static AccountId of(String value) {
        return new AccountId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
