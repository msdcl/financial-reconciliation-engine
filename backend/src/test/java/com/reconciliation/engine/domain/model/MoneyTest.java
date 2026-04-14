package com.reconciliation.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void shouldCreateMoneyFromAmount() {
        var money = Money.of(BigDecimal.valueOf(100), "USD");

        assertThat(money.amount()).isEqualByComparingTo("100");
        assertThat(money.currency().getCurrencyCode()).isEqualTo("USD");
    }

    @Test
    void shouldAddMoneyOfSameCurrency() {
        var a = Money.of(100.50, "USD");
        var b = Money.of(50.25, "USD");

        var result = a.add(b);

        assertThat(result.amount()).isEqualByComparingTo("150.75");
    }

    @Test
    void shouldSubtractMoneyOfSameCurrency() {
        var a = Money.of(100, "USD");
        var b = Money.of(30, "USD");

        var result = a.subtract(b);

        assertThat(result.amount()).isEqualByComparingTo("70");
    }

    @Test
    void shouldRejectMixedCurrencyAddition() {
        var usd = Money.of(100, "USD");
        var eur = Money.of(100, "EUR");

        assertThatThrownBy(() -> usd.add(eur))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Currency mismatch");
    }

    @Test
    void shouldDetectGreaterThanOrEqual() {
        var a = Money.of(100, "USD");
        var b = Money.of(50, "USD");

        assertThat(a.isGreaterThanOrEqual(b)).isTrue();
        assertThat(b.isGreaterThanOrEqual(a)).isFalse();
        assertThat(a.isGreaterThanOrEqual(a)).isTrue();
    }

    @Test
    void shouldRoundExcessScaleToCurrencyPrecision() {
        var money = Money.of(BigDecimal.valueOf(100.12345), "USD");

        assertThat(money.amount().scale()).isEqualTo(2);
        assertThat(money.amount()).isEqualByComparingTo("100.12");
    }
}
