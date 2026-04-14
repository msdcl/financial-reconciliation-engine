package com.reconciliation.engine.domain.model;

import com.reconciliation.engine.domain.event.*;
import com.reconciliation.engine.eventsourcing.Aggregate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;

public class Account extends Aggregate {

    private AccountId accountId;
    private String ownerId;
    private String ownerName;
    private Money balance;
    private AccountStatus status;

    public Account() {
        // For rehydration
    }

    public Account(AccountId accountId) {
        this.accountId = accountId;
    }

    // --- Commands ---

    public static Account open(String ownerId, String ownerName, String currencyCode) {
        var account = new Account();
        var accountId = AccountId.generate();
        account.apply(new AccountOpenedEvent(
                accountId.value(),
                ownerId,
                ownerName,
                currencyCode,
                Instant.now()
        ));
        return account;
    }

    public void deposit(BigDecimal amount, String description, String idempotencyKey) {
        requireActive();
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Deposit amount must be positive");
        }
        apply(new MoneyDepositedEvent(
                accountId.value(),
                amount,
                balance.currency().getCurrencyCode(),
                description,
                idempotencyKey,
                Instant.now()
        ));
    }

    public void withdraw(BigDecimal amount, String description, String idempotencyKey) {
        requireActive();
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Withdrawal amount must be positive");
        }
        var withdrawalMoney = Money.of(amount, balance.currency().getCurrencyCode());
        if (!balance.isGreaterThanOrEqual(withdrawalMoney)) {
            throw new IllegalStateException(
                    "Insufficient balance: %s < %s".formatted(balance.amount(), amount));
        }
        apply(new MoneyWithdrawnEvent(
                accountId.value(),
                amount,
                balance.currency().getCurrencyCode(),
                description,
                idempotencyKey,
                Instant.now()
        ));
    }

    public void initiateTransferDebit(String targetAccountId, BigDecimal amount, String transferId) {
        requireActive();
        var debitMoney = Money.of(amount, balance.currency().getCurrencyCode());
        if (!balance.isGreaterThanOrEqual(debitMoney)) {
            throw new IllegalStateException(
                    "Insufficient balance for transfer: %s < %s".formatted(balance.amount(), amount));
        }
        apply(new TransferInitiatedEvent(
                accountId.value(),
                targetAccountId,
                amount,
                balance.currency().getCurrencyCode(),
                transferId,
                Instant.now()
        ));
    }

    public void completeTransferCredit(String sourceAccountId, BigDecimal amount, String transferId) {
        requireActive();
        apply(new TransferCompletedEvent(
                accountId.value(),
                sourceAccountId,
                amount,
                balance.currency().getCurrencyCode(),
                transferId,
                Instant.now()
        ));
    }

    public void failTransfer(String targetAccountId, BigDecimal amount, String transferId, String reason) {
        apply(new TransferFailedEvent(
                accountId.value(),
                targetAccountId,
                amount,
                balance.currency().getCurrencyCode(),
                transferId,
                reason,
                Instant.now()
        ));
    }

    // --- Event handlers (mutate state) ---

    @Override
    protected void mutate(DomainEvent event) {
        switch (event) {
            case AccountOpenedEvent e -> {
                this.accountId = AccountId.of(e.aggregateId());
                this.ownerId = e.ownerId();
                this.ownerName = e.ownerName();
                this.balance = Money.zero(e.currency());
                this.status = AccountStatus.ACTIVE;
            }
            case MoneyDepositedEvent e -> {
                this.balance = this.balance.add(Money.of(e.amount(), e.currency()));
            }
            case MoneyWithdrawnEvent e -> {
                this.balance = this.balance.subtract(Money.of(e.amount(), e.currency()));
            }
            case TransferInitiatedEvent e -> {
                // Debit the source account
                this.balance = this.balance.subtract(Money.of(e.amount(), e.currency()));
            }
            case TransferCompletedEvent e -> {
                // Credit the target account
                this.balance = this.balance.add(Money.of(e.amount(), e.currency()));
            }
            case TransferFailedEvent e -> {
                // Reverse the debit on the source account
                this.balance = this.balance.add(Money.of(e.amount(), e.currency()));
            }
        }
    }

    // --- Snapshot support ---

    public AccountSnapshot toSnapshot() {
        return new AccountSnapshot(
                accountId.value(),
                ownerId,
                ownerName,
                balance.amount(),
                balance.currency().getCurrencyCode(),
                status.name()
        );
    }

    public void restoreFromSnapshot(AccountSnapshot snapshot) {
        this.accountId = AccountId.of(snapshot.accountId());
        this.ownerId = snapshot.ownerId();
        this.ownerName = snapshot.ownerName();
        this.balance = Money.of(snapshot.balanceAmount(), snapshot.currency());
        this.status = AccountStatus.valueOf(snapshot.status());
    }

    // --- Getters ---

    public AccountId getAccountId() {
        return accountId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public Money getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    @Override
    public String getAggregateType() {
        return "Account";
    }

    private void requireActive() {
        if (status != AccountStatus.ACTIVE) {
            throw new IllegalStateException("Account is not active: " + status);
        }
    }

    public record AccountSnapshot(
            String accountId,
            String ownerId,
            String ownerName,
            BigDecimal balanceAmount,
            String currency,
            String status
    ) {
    }
}
