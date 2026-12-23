package com.shelflife.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class QuantityTest {

    @Test
    void piecesAreWholeNumbers() {
        assertThat(Quantity.toSteps(new BigDecimal("3"), 0, null)).isEqualTo(3);
        assertThat(Quantity.toSteps(new BigDecimal("3.00"), 0, null)).isEqualTo(3);
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("2.5"), 0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("quantity must be a whole number of pieces");
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("2.5"), 0, "bunch"))
                .hasMessage("quantity must be a whole number of bunch");
    }

    @Test
    void weightsBecomeStepsOfTheUnitsPrecision() {
        assertThat(Quantity.toSteps(new BigDecimal("1.25"), 2, "lb")).isEqualTo(125);
        assertThat(Quantity.toSteps(new BigDecimal("1.5"), 2, "lb")).isEqualTo(150);
        assertThat(Quantity.toSteps(new BigDecimal("2"), 2, "lb")).isEqualTo(200);
        assertThat(Quantity.toSteps(new BigDecimal("0.001"), 3, "kg")).isEqualTo(1);
        // A number written with an exponent, as some JSON writers do, is still read exactly.
        assertThat(Quantity.toSteps(new BigDecimal("1E+1"), 2, "lb")).isEqualTo(1000);
    }

    @Test
    void refusesTooManyDecimalsZeroNegativeAndHugeAmounts() {
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("1.255"), 2, "lb"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("quantity can have at most 2 decimal places for lb");
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("1.25"), 1, null))
                .hasMessage("quantity can have at most 1 decimal place");
        assertThatThrownBy(() -> Quantity.toSteps(BigDecimal.ZERO, 2, "lb"))
                .hasMessage("quantity must be greater than zero");
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("-1"), 0, null))
                .hasMessage("quantity must be greater than zero");
        assertThatThrownBy(() -> Quantity.toSteps(new BigDecimal("30000"), 5, "lb"))
                .hasMessage("quantity is too large");
        assertThatThrownBy(() -> Quantity.toSteps(BigDecimal.ONE, 6, "lb"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stockIsRoundedDownToStepsAndNeverNegative() {
        assertThat(Quantity.stockInSteps(new BigDecimal("12.759"), 2)).isEqualTo(1275);
        assertThat(Quantity.stockInSteps(new BigDecimal("2.9"), 0)).isEqualTo(2);
        assertThat(Quantity.stockInSteps(new BigDecimal("7"), 2)).isEqualTo(700);
        assertThat(Quantity.stockInSteps(new BigDecimal("0.004"), 2)).isZero();
        assertThat(Quantity.stockInSteps(new BigDecimal("-3"), 2)).isZero();
        assertThat(Quantity.stockInSteps(null, 0)).isZero();
        assertThat(Quantity.stockInSteps(new BigDecimal("30000"), 5)).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void stepsReadBackAsAmounts() {
        assertThat(Quantity.of(125, 2)).isEqualByComparingTo("1.25");
        assertThat(Quantity.of(125, 2).toPlainString()).isEqualTo("1.25");
        assertThat(Quantity.of(3, 0).toPlainString()).isEqualTo("3");
        assertThat(Quantity.of(null, 2)).isNull();
        assertThat(Quantity.format(Quantity.of(150, 2), "lb")).isEqualTo("1.50 lb");
        assertThat(Quantity.format(Quantity.of(4, 0), null)).isEqualTo("4");
    }
}
