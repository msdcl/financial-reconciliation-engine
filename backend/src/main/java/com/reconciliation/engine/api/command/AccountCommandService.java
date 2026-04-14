package com.reconciliation.engine.api.command;

import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.domain.model.AccountRepository;
import com.reconciliation.engine.observability.BusinessMetrics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Command-side application service. Drives the {@link Account} aggregate through the
 * event store under a single transaction per command. The outbox row is written in the
 * same transaction by {@link com.reconciliation.engine.eventsourcing.PostgresEventStore}.
 */
@Service
public class AccountCommandService {

    private final AccountRepository accountRepository;
    private final BusinessMetrics metrics;

    public AccountCommandService(AccountRepository accountRepository, BusinessMetrics metrics) {
        this.accountRepository = accountRepository;
        this.metrics = metrics;
    }

    @Transactional
    public String openAccount(String ownerId, String ownerName, String currency) {
        Account account = Account.open(ownerId, ownerName, currency);
        accountRepository.save(account);
        metrics.accountOpened();
        return account.getAccountId().value();
    }

    @Transactional
    public void deposit(String accountId, BigDecimal amount, String description, String idempotencyKey) {
        Account account = accountRepository.getById(accountId);
        account.deposit(amount, description, idempotencyKey);
        accountRepository.save(account);
        metrics.depositAccepted();
    }

    @Transactional
    public void withdraw(String accountId, BigDecimal amount, String description, String idempotencyKey) {
        Account account = accountRepository.getById(accountId);
        account.withdraw(amount, description, idempotencyKey);
        accountRepository.save(account);
        metrics.withdrawalAccepted();
    }
}
