package com.reconciliation.engine.reconciliation;

import com.reconciliation.engine.reconciliation.strategy.ExactMatchStrategy;
import com.reconciliation.engine.reconciliation.strategy.FuzzyMatchStrategy;
import com.reconciliation.engine.reconciliation.strategy.ToleranceMatchStrategy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MatchingStrategyTest {

    private final ExactMatchStrategy exact = new ExactMatchStrategy();
    private final ToleranceMatchStrategy tolerance = new ToleranceMatchStrategy();
    private final FuzzyMatchStrategy fuzzy = new FuzzyMatchStrategy();

    @Test
    void exactMatchFindsIdenticalAmountAndDate() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        var stmt = stmt(new BigDecimal("100.00"), t, "Coffee");
        var txn = txn(new BigDecimal("100.00"), t, "Coffee");

        Optional<MatchResult> result = exact.match(stmt, List.of(txn));

        assertThat(result).isPresent();
        assertThat(result.get().confidence()).isEqualTo(1.0);
        assertThat(result.get().strategyName()).isEqualTo("EXACT");
    }

    @Test
    void exactMatchSkipsDifferentCurrency() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        var stmt = stmt(new BigDecimal("100.00"), t, "Coffee");
        var txn = new InternalTransaction(UUID.randomUUID(), "acc-1", "DEPOSIT",
                new BigDecimal("100.00"), "EUR", "Coffee", t);

        assertThat(exact.match(stmt, List.of(txn))).isEmpty();
    }

    @Test
    void toleranceMatchAcceptsPennyDifference() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        var stmt = stmt(new BigDecimal("100.00"), t, "Coffee");
        var txn = txn(new BigDecimal("100.01"), t, "Coffee");

        Optional<MatchResult> result = tolerance.match(stmt, List.of(txn));

        assertThat(result).isPresent();
        assertThat(result.get().strategyName()).isEqualTo("TOLERANCE");
        assertThat(result.get().confidence()).isLessThan(1.0).isGreaterThan(0.85);
    }

    @Test
    void toleranceMatchRejectsLargeDifference() {
        Instant t = Instant.parse("2026-04-10T10:00:00Z");
        var stmt = stmt(new BigDecimal("100.00"), t, "Coffee");
        var txn = txn(new BigDecimal("105.00"), t, "Coffee");

        assertThat(tolerance.match(stmt, List.of(txn))).isEmpty();
    }

    @Test
    void fuzzyMatchAllowsDateDriftWithSimilarDescription() {
        var stmt = stmt(new BigDecimal("100.00"), Instant.parse("2026-04-10T10:00:00Z"),
                "STARBUCKS COFFEE #1234");
        var txn = txn(new BigDecimal("100.00"), Instant.parse("2026-04-12T10:00:00Z"),
                "Starbucks Coffee");

        Optional<MatchResult> result = fuzzy.match(stmt, List.of(txn));

        assertThat(result).isPresent();
        assertThat(result.get().strategyName()).isEqualTo("FUZZY");
    }

    @Test
    void fuzzyMatchRejectsDescriptionsBelowThreshold() {
        var stmt = stmt(new BigDecimal("100.00"), Instant.parse("2026-04-10T10:00:00Z"),
                "Apple Store");
        var txn = txn(new BigDecimal("100.00"), Instant.parse("2026-04-11T10:00:00Z"),
                "Spotify");

        assertThat(fuzzy.match(stmt, List.of(txn))).isEmpty();
    }

    @Test
    void fuzzyMatchRejectsDateOutsideWindow() {
        var stmt = stmt(new BigDecimal("100.00"), Instant.parse("2026-04-10T10:00:00Z"),
                "Coffee shop");
        var txn = txn(new BigDecimal("100.00"), Instant.parse("2026-04-20T10:00:00Z"),
                "Coffee shop");

        assertThat(fuzzy.match(stmt, List.of(txn))).isEmpty();
    }

    private ExternalStatement stmt(BigDecimal amount, Instant postedAt, String description) {
        return new ExternalStatement(UUID.randomUUID(), "BANK1", "acc-1", "ext-1",
                amount, "USD", description, postedAt, false, null);
    }

    private InternalTransaction txn(BigDecimal amount, Instant occurredAt, String description) {
        return new InternalTransaction(UUID.randomUUID(), "acc-1", "DEPOSIT",
                amount, "USD", description, occurredAt);
    }
}
