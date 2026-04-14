package com.reconciliation.engine.domain.model;

import com.reconciliation.engine.domain.event.AccountOpenedEvent;
import com.reconciliation.engine.domain.event.MoneyDepositedEvent;
import com.reconciliation.engine.domain.event.MoneyWithdrawnEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    @Test
    void shouldOpenAccountWithZeroBalance() {
        var account = Account.open("user-1", "Alice", "USD");

        assertThat(account.getOwnerName()).isEqualTo("Alice");
        assertThat(account.getBalance().amount()).isEqualByComparingTo("0");
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getVersion()).isEqualTo(1);
        assertThat(account.getUncommittedEvents())
                .hasSize(1)
                .allMatch(e -> e instanceof AccountOpenedEvent);
    }

    @Test
    void shouldDepositMoney() {
        var account = Account.open("user-1", "Alice", "USD");
        account.clearUncommittedEvents();

        account.deposit(BigDecimal.valueOf(500), "Initial", "key-1");

        assertThat(account.getBalance().amount()).isEqualByComparingTo("500");
        assertThat(account.getVersion()).isEqualTo(2);
        assertThat(account.getUncommittedEvents())
                .hasSize(1)
                .allMatch(e -> e instanceof MoneyDepositedEvent);
    }

    @Test
    void shouldWithdrawMoneyWhenBalanceSufficient() {
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(1000), "Init", "k1");

        account.withdraw(BigDecimal.valueOf(300), "Bills", "k2");

        assertThat(account.getBalance().amount()).isEqualByComparingTo("700");
        assertThat(account.getUncommittedEvents())
                .filteredOn(e -> e instanceof MoneyWithdrawnEvent)
                .hasSize(1);
    }

    @Test
    void shouldRejectWithdrawalWhenInsufficientBalance() {
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(100), "Init", "k1");

        assertThatThrownBy(() -> account.withdraw(BigDecimal.valueOf(500), "Too much", "k2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Insufficient");
    }

    @Test
    void shouldRejectNegativeDeposit() {
        var account = Account.open("user-1", "Alice", "USD");

        assertThatThrownBy(() -> account.deposit(BigDecimal.valueOf(-10), "Bad", "k1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRehydrateFromEventHistory() {
        var original = Account.open("user-1", "Alice", "USD");
        original.deposit(BigDecimal.valueOf(1000), "Init", "k1");
        original.withdraw(BigDecimal.valueOf(200), "Bills", "k2");
        original.deposit(BigDecimal.valueOf(50), "Refund", "k3");

        var history = original.getUncommittedEvents();
        var rehydrated = new Account();
        rehydrated.rehydrate(history);

        assertThat(rehydrated.getBalance().amount()).isEqualByComparingTo("850");
        assertThat(rehydrated.getOwnerName()).isEqualTo("Alice");
        assertThat(rehydrated.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(rehydrated.getVersion()).isEqualTo(4);
        assertThat(rehydrated.getUncommittedEvents()).isEmpty();
    }

    @Test
    void shouldRoundTripThroughSnapshot() {
        var account = Account.open("user-1", "Alice", "USD");
        account.deposit(BigDecimal.valueOf(1000), "Init", "k1");
        account.withdraw(BigDecimal.valueOf(150), "Bill", "k2");

        var snapshot = account.toSnapshot();
        var restored = new Account();
        restored.restoreFromSnapshot(snapshot);

        assertThat(restored.getBalance().amount()).isEqualByComparingTo("850");
        assertThat(restored.getOwnerName()).isEqualTo("Alice");
        assertThat(restored.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    }
}
