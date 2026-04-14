package com.reconciliation.engine.reconciliation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reconciliation.engine.domain.model.TransactionType;
import com.reconciliation.engine.ai.AiAgentClient;
import com.reconciliation.engine.observability.BusinessMetrics;
import com.reconciliation.engine.readmodel.TransactionHistoryRepository;
import com.reconciliation.engine.readmodel.TransactionHistoryView;
import com.reconciliation.engine.reconciliation.strategy.CompositeMatchingStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates a single reconciliation run for a date range.
 *
 * <ol>
 *   <li>Load all internal transactions in the period</li>
 *   <li>Load all external statements in the period</li>
 *   <li>For each statement, ask the {@link CompositeMatchingStrategy} for a match against
 *       the still-unmatched internal pool. On match: pair them, remove from pool.</li>
 *   <li>Anything left in the internal pool → MISSING_EXTERNAL discrepancy</li>
 *   <li>Anything still unmatched in statements → MISSING_INTERNAL discrepancy</li>
 *   <li>Detect duplicates: two statements that resolved to the same internal txn (handled
 *       at match time by keeping a "claimed" set)</li>
 * </ol>
 */
@Component
public class ReconciliationEngine {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationEngine.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final TransactionHistoryRepository transactionHistoryRepository;
    private final ExternalStatementRepository externalStatementRepository;
    private final ReconciliationRunRepository runRepository;
    private final DiscrepancyRepository discrepancyRepository;
    private final CompositeMatchingStrategy matcher;
    private final BusinessMetrics metrics;
    private final AiAgentClient aiAgentClient;

    public ReconciliationEngine(TransactionHistoryRepository transactionHistoryRepository,
                                ExternalStatementRepository externalStatementRepository,
                                ReconciliationRunRepository runRepository,
                                DiscrepancyRepository discrepancyRepository,
                                CompositeMatchingStrategy matcher,
                                BusinessMetrics metrics,
                                AiAgentClient aiAgentClient) {
        this.transactionHistoryRepository = transactionHistoryRepository;
        this.externalStatementRepository = externalStatementRepository;
        this.runRepository = runRepository;
        this.discrepancyRepository = discrepancyRepository;
        this.matcher = matcher;
        this.metrics = metrics;
        this.aiAgentClient = aiAgentClient;
    }

    @Transactional
    public UUID reconcile(Instant periodStart, Instant periodEnd) {
        UUID runId = runRepository.createRun(periodStart, periodEnd);
        Instant startedAt = Instant.now();
        metrics.reconciliationStarted();
        log.info("Reconciliation run {} started for period {} → {}", runId, periodStart, periodEnd);

        try {
            List<InternalTransaction> internalTxns = loadInternalTransactions(periodStart, periodEnd);
            List<ExternalStatement> externalStmts = externalStatementRepository.findInPeriod(periodStart, periodEnd);

            // Pool indexed by accountId. We DON'T mutate it as we match — instead
            // we track claimed IDs separately so a second statement can still see the
            // already-matched txn and be classified as a DUPLICATE.
            Map<String, List<InternalTransaction>> poolByAccount = new HashMap<>();
            for (InternalTransaction txn : internalTxns) {
                poolByAccount.computeIfAbsent(txn.accountId(), k -> new ArrayList<>()).add(txn);
            }

            int matchedCount = 0;
            int discrepancyCount = 0;
            Set<UUID> claimedInternalIds = new HashSet<>();
            List<ExternalStatement> unmatchedStmts = new ArrayList<>();

            for (ExternalStatement stmt : externalStmts) {
                List<InternalTransaction> accountPool = poolByAccount.getOrDefault(stmt.accountRef(), List.of());
                List<InternalTransaction> unclaimed = accountPool.stream()
                        .filter(t -> !claimedInternalIds.contains(t.transactionId()))
                        .toList();

                Optional<MatchResult> matchOpt = matcher.findMatch(stmt, unclaimed);
                if (matchOpt.isPresent()) {
                    MatchResult match = matchOpt.get();
                    claimedInternalIds.add(match.transaction().transactionId());
                    externalStatementRepository.markMatched(stmt.statementId(), match.transaction().transactionId());
                    matchedCount++;
                    continue;
                }

                // No unclaimed match. Could still be a DUPLICATE: check if the statement WOULD
                // have matched an already-claimed internal txn in the same account.
                Optional<MatchResult> duplicateMatch = matcher.findMatch(stmt, accountPool);
                if (duplicateMatch.isPresent()
                        && claimedInternalIds.contains(duplicateMatch.get().transaction().transactionId())) {
                    discrepancyRepository.insert(
                            runId, DiscrepancyType.DUPLICATE, stmt.accountRef(),
                            duplicateMatch.get().transaction().transactionId(), stmt.statementId(),
                            BigDecimal.ZERO,
                            details("duplicate", "strategy", duplicateMatch.get().strategyName(),
                                    "externalRef", stmt.externalRef())
                    );
                    discrepancyCount++;
                    continue;
                }

                unmatchedStmts.add(stmt);
            }

            // Internal txns that were never claimed: no external statement matches them
            for (List<InternalTransaction> accountTxns : poolByAccount.values()) {
                for (InternalTransaction orphan : accountTxns) {
                    if (claimedInternalIds.contains(orphan.transactionId())) continue;
                    discrepancyRepository.insert(
                            runId, DiscrepancyType.MISSING_EXTERNAL, orphan.accountId(),
                            orphan.transactionId(), null, orphan.amount(),
                            details("internal_no_external",
                                    "type", orphan.transactionType(),
                                    "amount", orphan.amount().toPlainString(),
                                    "occurredAt", orphan.occurredAt().toString())
                    );
                    discrepancyCount++;
                }
            }

            // External statements with no internal txn
            for (ExternalStatement stmt : unmatchedStmts) {
                discrepancyRepository.insert(
                        runId, DiscrepancyType.MISSING_INTERNAL, stmt.accountRef(),
                        null, stmt.statementId(), stmt.amount(),
                        details("external_no_internal",
                                "bankCode", stmt.bankCode(),
                                "externalRef", stmt.externalRef(),
                                "amount", stmt.amount().toPlainString())
                );
                discrepancyCount++;
            }

            runRepository.completeRun(runId, internalTxns.size(), externalStmts.size(),
                    matchedCount, discrepancyCount);
            Duration elapsed = Duration.between(startedAt, Instant.now());
            metrics.reconciliationCompleted(matchedCount, discrepancyCount, elapsed);
            log.info("Reconciliation run {} completed: internal={} external={} matched={} discrepancies={}",
                    runId, internalTxns.size(), externalStmts.size(), matchedCount, discrepancyCount);

            // Async: send all discrepancies in this run to the AI agent for classification
            if (discrepancyCount > 0) {
                List<Discrepancy> allDiscrepancies = discrepancyRepository.findByRun(runId);
                aiAgentClient.classifyAsync(allDiscrepancies);
            }

            return runId;
        } catch (RuntimeException ex) {
            log.error("Reconciliation run {} failed: {}", runId, ex.getMessage(), ex);
            runRepository.failRun(runId, ex.getMessage());
            throw ex;
        }
    }

    private List<InternalTransaction> loadInternalTransactions(Instant from, Instant to) {
        return transactionHistoryRepository.findInPeriod(from, to).stream()
                .map(this::toInternalTransaction)
                .toList();
    }

    /**
     * transaction_history stores amounts unsigned with type-as-direction. Convert to a signed
     * amount that aligns with {@link ExternalStatement#amount()} (positive=credit, negative=debit).
     */
    private InternalTransaction toInternalTransaction(TransactionHistoryView view) {
        BigDecimal signed = switch (TransactionType.valueOf(view.transactionType())) {
            case DEPOSIT, TRANSFER_CREDIT -> view.amount();
            case WITHDRAWAL, TRANSFER_DEBIT -> view.amount().negate();
        };
        return new InternalTransaction(
                view.transactionId(),
                view.accountId(),
                view.transactionType(),
                signed,
                view.currency(),
                view.description(),
                view.occurredAt()
        );
    }

    private static String details(String reason, String... kv) {
        try {
            Map<String, String> map = new java.util.LinkedHashMap<>();
            map.put("reason", reason);
            for (int i = 0; i + 1 < kv.length; i += 2) {
                map.put(kv[i], kv[i + 1]);
            }
            return MAPPER.writeValueAsString(map);
        } catch (Exception e) {
            return "{\"reason\":\"" + reason + "\"}";
        }
    }
}
