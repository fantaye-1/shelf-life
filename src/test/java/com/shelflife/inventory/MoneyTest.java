package com.shelflife.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void multipliesCentsExactly() {
        assertThat(Money.times(199, 3)).isEqualTo(597);
        assertThat(Money.times(0, 10)).isZero();
    }

    @Test
    void weightsAreCostedFromThePricePerWholeUnitRoundedHalfUp() {
        // 1.25 lb at $5.99/lb = 748.75 cents
        assertThat(Money.times(599, 125, 2)).isEqualTo(749);
        // 0.10 lb at $2.45/lb = 24.5 cents
        assertThat(Money.times(245, 10, 2)).isEqualTo(25);
        // 0.10 lb at $2.44/lb = 24.4 cents
        assertThat(Money.times(244, 10, 2)).isEqualTo(24);
        assertThat(Money.times(199, 3, 0)).isEqualTo(597);
        assertThat(Money.times(1000, 1, 3)).isEqualTo(1);
        assertThatThrownBy(() -> Money.times(100, 1, 6)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void largeTotalsDoNotOverflowInt() {
        assertThat(Money.times(Integer.MAX_VALUE, 2)).isEqualTo(2L * Integer.MAX_VALUE);
    }

    @Test
    void rejectsNegativeInputs() {
        assertThatThrownBy(() -> Money.times(-1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.times(1, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void formatsAsDollars() {
        assertThat(Money.format(1234)).isEqualTo("$12.34");
        assertThat(Money.format(5)).isEqualTo("$0.05");
        assertThat(Money.format(0)).isEqualTo("$0.00");
        assertThat(Money.format(-250)).isEqualTo("-$2.50");
    }
}
