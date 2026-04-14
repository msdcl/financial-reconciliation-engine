package com.reconciliation.engine.reconciliation;

/**
 * Pairing of an external statement to an internal transaction by some strategy.
 * {@code confidence} is informational (1.0 = exact, lower = fuzzier).
 */
public record MatchResult(
        ExternalStatement statement,
        InternalTransaction transaction,
        String strategyName,
        double confidence
) {
}
