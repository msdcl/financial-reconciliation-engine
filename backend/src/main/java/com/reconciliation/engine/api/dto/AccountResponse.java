package com.reconciliation.engine.api.dto;

import com.reconciliation.engine.domain.model.Account;
import com.reconciliation.engine.readmodel.AccountBalanceView;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountResponse(
        String accountId,
        String ownerId,
        String ownerName,
        BigDecimal balance,
        String currency,
        String status,
        long version,
        Instant updatedAt
) {

    public static AccountResponse fromView(AccountBalanceView view) {
        return new AccountResponse(
                view.accountId(),
                view.ownerId(),
                view.ownerName(),
                view.balance(),
                view.currency(),
                view.status(),
                view.lastEventVersion(),
                view.updatedAt()
        );
    }

    public static AccountResponse fromAggregate(Account account, Instant at) {
        return new AccountResponse(
                account.getAccountId().value(),
                account.getOwnerId(),
                account.getOwnerName(),
                account.getBalance().amount(),
                account.getBalance().currency().getCurrencyCode(),
                account.getStatus().name(),
                account.getVersion(),
                at
        );
    }
}
