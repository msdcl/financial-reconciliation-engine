package com.reconciliation.engine.reconciliation;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Synthetic bank API. Given a set of "true" transactions, returns statements that
 * resemble what a bank would post — with configurable error rates injected so the
 * reconciliation engine actually has discrepancies to find.
 *
 * <p>Default error mix:
 * <ul>
 *   <li>5% missing (statement dropped — engine reports MISSING_EXTERNAL)</li>
 *   <li>2% amount mismatch (off by ±0.50 — engine reports MISSING_INTERNAL since strategies fail)</li>
 *   <li>1% duplicate (same statement emitted twice — engine reports DUPLICATE)</li>
 * </ul>
 */
@Component
public class MockBankApiClient {

    public record TruthTransaction(
            String accountRef, BigDecimal signedAmount, String currency,
            String description, Instant occurredAt
    ) {}

    public record FetchOptions(
            String bankCode,
            double missingRate,
            double amountMismatchRate,
            double duplicateRate,
            long randomSeed
    ) {
        public static FetchOptions defaults(String bankCode) {
            return new FetchOptions(bankCode, 0.05, 0.02, 0.01, System.currentTimeMillis());
        }
    }

    public List<ExternalStatement> fetchStatements(List<TruthTransaction> truth, FetchOptions options) {
        Random rng = new Random(options.randomSeed());
        List<ExternalStatement> out = new ArrayList<>(truth.size());

        for (TruthTransaction t : truth) {
            double roll = rng.nextDouble();
            if (roll < options.missingRate()) {
                continue; // drop entirely
            }
            BigDecimal amount = t.signedAmount();
            if (roll < options.missingRate() + options.amountMismatchRate()) {
                amount = amount.add(rng.nextBoolean() ? new BigDecimal("0.50") : new BigDecimal("-0.50"));
            }
            ExternalStatement stmt = new ExternalStatement(
                    UUID.randomUUID(),
                    options.bankCode(),
                    t.accountRef(),
                    "ext-" + UUID.randomUUID(),
                    amount,
                    t.currency(),
                    t.description(),
                    t.occurredAt(),
                    false, null
            );
            out.add(stmt);

            if (rng.nextDouble() < options.duplicateRate()) {
                out.add(new ExternalStatement(
                        UUID.randomUUID(), options.bankCode(), t.accountRef(),
                        "ext-" + UUID.randomUUID(), amount, t.currency(),
                        t.description() + " (dup)", t.occurredAt(), false, null
                ));
            }
        }
        return out;
    }
}
