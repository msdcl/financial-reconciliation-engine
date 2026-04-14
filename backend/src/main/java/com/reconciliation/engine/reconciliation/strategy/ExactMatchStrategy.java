package com.reconciliation.engine.reconciliation.strategy;

import com.reconciliation.engine.reconciliation.ExternalStatement;
import com.reconciliation.engine.reconciliation.InternalTransaction;
import com.reconciliation.engine.reconciliation.MatchResult;
import com.reconciliation.engine.reconciliation.MatchingStrategy;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Highest priority. Matches when amount, currency, and posted date are all
 * exactly equal (down to the same calendar day). This is what most reconciliations
 * succeed on; the fuzzier strategies only fire when this fails.
 */
@Component
public class ExactMatchStrategy implements MatchingStrategy {

    private static final Duration SAME_DAY = Duration.ofHours(24);

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public String name() {
        return "EXACT";
    }

    @Override
    public Optional<MatchResult> match(ExternalStatement statement, List<InternalTransaction> candidates) {
        for (InternalTransaction candidate : candidates) {
            if (!candidate.currency().equals(statement.currency())) continue;
            if (candidate.amount().compareTo(statement.amount()) != 0) continue;
            if (Duration.between(candidate.occurredAt(), statement.postedAt()).abs().compareTo(SAME_DAY) > 0) continue;
            return Optional.of(new MatchResult(statement, candidate, name(), 1.0));
        }
        return Optional.empty();
    }
}
