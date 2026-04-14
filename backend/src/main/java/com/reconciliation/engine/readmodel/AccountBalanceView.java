package com.reconciliation.engine.readmodel;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountBalanceView(
        String accountId,
        String ownerId,
        String ownerName,
        BigDecimal balance,
        String currency,
        String status,
        long lastEventVersion,
        Instant updatedAt
) {}
