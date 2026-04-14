package com.reconciliation.engine.reconciliation;

public enum DiscrepancyType {
    /** Internal txn exists but no external statement matches it. */
    MISSING_EXTERNAL,
    /** External statement exists but no internal txn matches it. */
    MISSING_INTERNAL,
    /** Same txn matched but amounts differ beyond tolerance. */
    AMOUNT_MISMATCH,
    /** Same txn matched but date drift exceeds the fuzzy window. */
    DATE_MISMATCH,
    /** Two external statements collide on the same internal txn. */
    DUPLICATE
}
