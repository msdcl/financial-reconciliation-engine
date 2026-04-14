package com.reconciliation.engine.reconciliation;

import java.util.List;
import java.util.Optional;

/**
 * Strategy interface for matching one external statement against a pool of internal
 * transactions. Strategies are invoked in {@link #priority()} order (lowest first).
 *
 * <p>Returning a present {@link MatchResult} signals "I matched this statement to that
 * internal txn"; the engine then removes the matched internal txn from the pool so it
 * can't be matched twice.
 */
public interface MatchingStrategy {

    /** Lower numbers run first. Exact match should be 0, fuzzy 10, tolerance 20, etc. */
    int priority();

    /** Human-readable strategy name (used in discrepancy details). */
    String name();

    /**
     * @param statement the external bank line item being matched
     * @param candidates the still-unmatched pool of internal transactions for that account
     */
    Optional<MatchResult> match(ExternalStatement statement, List<InternalTransaction> candidates);
}
