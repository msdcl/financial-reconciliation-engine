package com.reconciliation.engine.api.idempotency;

import java.time.Instant;

public record IdempotencyRecord(
        String key,
        String requestMethod,
        String requestPath,
        int responseStatus,
        String responseBody,
        Instant createdAt,
        Instant expiresAt
) {
}
