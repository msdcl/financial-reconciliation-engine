package com.reconciliation.engine.reconciliation.strategy;

import com.reconciliation.engine.reconciliation.ExternalStatement;
import com.reconciliation.engine.reconciliation.InternalTransaction;
import com.reconciliation.engine.reconciliation.MatchResult;
import com.reconciliation.engine.reconciliation.MatchingStrategy;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Iterates over the registered strategies in priority order and returns the first
 * match found. Spring auto-injects every {@link MatchingStrategy} bean, so adding a
 * new strategy is just dropping a new {@code @Component} into the package.
 */
@Component
public class CompositeMatchingStrategy {

    private final List<MatchingStrategy> orderedStrategies;

    public CompositeMatchingStrategy(List<MatchingStrategy> strategies) {
        this.orderedStrategies = strategies.stream()
                .sorted(Comparator.comparingInt(MatchingStrategy::priority))
                .toList();
    }

    public Optional<MatchResult> findMatch(ExternalStatement statement, List<InternalTransaction> candidates) {
        for (MatchingStrategy strategy : orderedStrategies) {
            Optional<MatchResult> result = strategy.match(statement, candidates);
            if (result.isPresent()) return result;
        }
        return Optional.empty();
    }

    public List<String> strategyNames() {
        return orderedStrategies.stream().map(MatchingStrategy::name).toList();
    }
}
