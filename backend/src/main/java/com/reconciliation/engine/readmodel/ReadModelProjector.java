package com.reconciliation.engine.readmodel;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.DomainEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.event.MoneyWithdrawnEvent;
import com.reconciliation.engine.domain.event.TransferCompletedEvent;
import com.reconciliation.engine.domain.event.TransferFailedEvent;
import com.reconciliation.engine.domain.event.TransferInitiatedEvent;
import com.reconciliation.engine.domain.model.AccountStatus;
import com.reconciliation.engine.domain.model.TransactionType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Pure projection logic — no Kafka, no Redis dependencies. Used by both the
 * Kafka listener (live updates) and the ProjectionRebuilder (rebuild-from-events).
 */
@Component
public class ReadModelProjector {

    private final AccountBalanceRepository accountBalanceRepository;
    private final TransactionHistoryRepository transactionHistoryRepository;

    public ReadModelProjector(AccountBalanceRepository accountBalanceRepository,
                              TransactionHistoryRepository transactionHistoryRepository) {
        this.accountBalanceRepository = accountBalanceRepository;
        this.transactionHistoryRepository = transactionHistoryRepository;
    }

    public void project(DomainEvent event, long version) {
        switch (event) {
            case AccountOpenedEvent e -> accountBalanceRepository.upsert(
                    e.aggregateId(),
                    e.ownerId(),
                    e.ownerName(),
                    BigDecimal.ZERO,
                    e.currency(),
                    AccountStatus.ACTIVE.name(),
                    version
            );
            case MoneyDepositedEvent e -> {
                AccountBalanceView current = currentOrThrow(e.aggregateId());
                BigDecimal newBalance = current.balance().add(e.amount());
                accountBalanceRepository.upsert(
                        e.aggregateId(), current.ownerId(), current.ownerName(),
                        newBalance, e.currency(), current.status(), version
                );
                transactionHistoryRepository.insertIfAbsent(
                        e.aggregateId(), version, TransactionType.DEPOSIT.name(),
                        e.amount(), e.currency(), newBalance,
                        e.description(), e.idempotencyKey(), e.occurredAt()
                );
            }
            case MoneyWithdrawnEvent e -> {
                AccountBalanceView current = currentOrThrow(e.aggregateId());
                BigDecimal newBalance = current.balance().subtract(e.amount());
                accountBalanceRepository.upsert(
                        e.aggregateId(), current.ownerId(), current.ownerName(),
                        newBalance, e.currency(), current.status(), version
                );
                transactionHistoryRepository.insertIfAbsent(
                        e.aggregateId(), version, TransactionType.WITHDRAWAL.name(),
                        e.amount(), e.currency(), newBalance,
                        e.description(), e.idempotencyKey(), e.occurredAt()
                );
            }
            case TransferInitiatedEvent e -> {
                AccountBalanceView current = currentOrThrow(e.aggregateId());
                BigDecimal newBalance = current.balance().subtract(e.amount());
                accountBalanceRepository.upsert(
                        e.aggregateId(), current.ownerId(), current.ownerName(),
                        newBalance, e.currency(), current.status(), version
                );
                transactionHistoryRepository.insertIfAbsent(
                        e.aggregateId(), version, TransactionType.TRANSFER_DEBIT.name(),
                        e.amount(), e.currency(), newBalance,
                        "Transfer to " + e.targetAccountId(), e.transferId(), e.occurredAt()
                );
            }
            case TransferCompletedEvent e -> {
                AccountBalanceView current = currentOrThrow(e.aggregateId());
                BigDecimal newBalance = current.balance().add(e.amount());
                accountBalanceRepository.upsert(
                        e.aggregateId(), current.ownerId(), current.ownerName(),
                        newBalance, e.currency(), current.status(), version
                );
                transactionHistoryRepository.insertIfAbsent(
                        e.aggregateId(), version, TransactionType.TRANSFER_CREDIT.name(),
                        e.amount(), e.currency(), newBalance,
                        "Transfer from " + e.sourceAccountId(), e.transferId(), e.occurredAt()
                );
            }
            case TransferFailedEvent e -> {
                // Reverse the debit on the source account
                AccountBalanceView current = currentOrThrow(e.aggregateId());
                BigDecimal newBalance = current.balance().add(e.amount());
                accountBalanceRepository.upsert(
                        e.aggregateId(), current.ownerId(), current.ownerName(),
                        newBalance, e.currency(), current.status(), version
                );
            }
        }
    }

    private AccountBalanceView currentOrThrow(String accountId) {
        Optional<AccountBalanceView> current = accountBalanceRepository.findById(accountId);
        return current.orElseThrow(() -> new IllegalStateException(
                "No account_balances row for " + accountId + " — projection out of order"));
    }
}
