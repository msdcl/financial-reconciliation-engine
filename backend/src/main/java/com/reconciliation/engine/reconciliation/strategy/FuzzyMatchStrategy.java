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
 * Third (lowest) priority. Matches when amounts are exact but the date drifted up to
 * {@code DATE_TOLERANCE_DAYS} days, AND the description Levenshtein-similarity meets
 * a threshold. Catches cases where the bank posts on T+1 or rewords merchant names.
 */
@Component
public class FuzzyMatchStrategy implements MatchingStrategy {

    private static final long DATE_TOLERANCE_DAYS = 3;
    private static final double DESCRIPTION_SIMILARITY_THRESHOLD = 0.6;

    @Override
    public int priority() {
        return 20;
    }

    @Override
    public String name() {
        return "FUZZY";
    }

    @Override
    public Optional<MatchResult> match(ExternalStatement statement, List<InternalTransaction> candidates) {
        InternalTransaction best = null;
        double bestSimilarity = 0;

        for (InternalTransaction candidate : candidates) {
            if (!candidate.currency().equals(statement.currency())) continue;
            if (candidate.amount().compareTo(statement.amount()) != 0) continue;
            long daysApart = Duration.between(candidate.occurredAt(), statement.postedAt()).abs().toDays();
            if (daysApart > DATE_TOLERANCE_DAYS) continue;

            double similarity = descriptionSimilarity(statement.description(), candidate.description());
            if (similarity < DESCRIPTION_SIMILARITY_THRESHOLD) continue;

            if (similarity > bestSimilarity) {
                bestSimilarity = similarity;
                best = candidate;
            }
        }

        return best == null
                ? Optional.empty()
                : Optional.of(new MatchResult(statement, best, name(), bestSimilarity));
    }

    /** Levenshtein-distance-derived similarity in [0, 1]. Null/empty inputs collapse to 0/1. */
    static double descriptionSimilarity(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        int distance = levenshtein(a.toLowerCase(), b.toLowerCase());
        int maxLen = Math.max(a.length(), b.length());
        return 1.0 - ((double) distance / maxLen);
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = curr; curr = tmp;
        }
        return prev[b.length()];
    }
}
