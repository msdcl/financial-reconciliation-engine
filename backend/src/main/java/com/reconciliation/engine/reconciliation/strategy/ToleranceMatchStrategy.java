package com.reconciliation.engine.reconciliation.strategy;

import com.reconciliation.engine.reconciliation.ExternalStatement;
import com.reconciliation.engine.reconciliation.InternalTransaction;
import com.reconciliation.engine.reconciliation.MatchResult;
import com.reconciliation.engine.reconciliation.MatchingStrategy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Second priority. Matches amounts within a small tolerance (default ±$0.01) to
 * absorb FX rounding and gateway truncation. Date must still be the same calendar day.
 */
@Component
public class ToleranceMatchStrategy implements MatchingStrategy {

    private static final BigDecimal AMOUNT_TOLERANCE = new BigDecimal("0.01");
    private static final Duration SAME_DAY = Duration.ofHours(24);

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public String name() {
        return "TOLERANCE";
    }

    @Override
    public Optional<MatchResult> match(ExternalStatement statement, List<InternalTransaction> candidates) {
        for (InternalTransaction candidate : candidates) {
            if (!candidate.currency().equals(statement.currency())) continue;
            BigDecimal diff = candidate.amount().subtract(statement.amount()).abs();
            if (diff.compareTo(AMOUNT_TOLERANCE) > 0) continue;
            if (Duration.between(candidate.occurredAt(), statement.postedAt()).abs().compareTo(SAME_DAY) > 0) continue;
            // Confidence drops linearly with the size of the diff (0.99 down to ~0.90)
            double confidence = 1.0 - (diff.doubleValue() / AMOUNT_TOLERANCE.doubleValue() * 0.10);
            return Optional.of(new MatchResult(statement, candidate, name(), confidence));
        }
        return Optional.empty();
    }
}
