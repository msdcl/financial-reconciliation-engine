package com.reconciliation.engine.api.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record ReconciliationRunRequest(
        @NotNull Instant periodStart,
        @NotNull Instant periodEnd
) {
}
