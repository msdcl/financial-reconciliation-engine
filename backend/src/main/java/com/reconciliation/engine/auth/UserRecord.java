package com.reconciliation.engine.auth;

import java.time.Instant;
import java.util.UUID;

public record UserRecord(
        UUID userId,
        String username,
        String displayName,
        String passwordHash,
        boolean enabled,
        Instant createdAt
) {
}
