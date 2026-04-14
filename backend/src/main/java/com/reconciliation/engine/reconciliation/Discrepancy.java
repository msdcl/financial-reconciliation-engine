package com.reconciliation.engine.reconciliation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record Discrepancy(
        UUID discrepancyId,
        UUID runId,
        DiscrepancyType type,
        DiscrepancyStatus status,
        String accountId,
        UUID internalTxnId,
        UUID externalStmtId,
        BigDecimal amountDiff,
        String detailsJson,
        Instant createdAt,
        Instant resolvedAt,
        String resolvedBy
) {
}
