package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ExpiryDatesTest {

    @Test
    void readsTheWaysDatesAreTyped() {
        LocalDate newYearsEve = LocalDate.of(2026, 12, 31);
        assertThat(ExpiryDates.parse("12/31/2026")).isEqualTo(newYearsEve);
        assertThat(ExpiryDates.parse(" 12/31/26 ")).isEqualTo(newYearsEve);
        assertThat(ExpiryDates.parse("12-31-2026")).isEqualTo(newYearsEve);
        assertThat(ExpiryDates.parse("12.31.2026")).isEqualTo(newYearsEve);
        assertThat(ExpiryDates.parse("2026-12-31")).isEqualTo(newYearsEve);
        assertThat(ExpiryDates.parse("1/5/2027")).isEqualTo(LocalDate.of(2027, 1, 5));
    }

    @Test
    void ignoresWhatIsNotARealDate() {
        assertThat(ExpiryDates.parse(null)).isNull();
        assertThat(ExpiryDates.parse("")).isNull();
        assertThat(ExpiryDates.parse("soon")).isNull();
        assertThat(ExpiryDates.parse("31/12/2026")).isNull();
        assertThat(ExpiryDates.parse("2/30/2026")).isNull();
        assertThat(ExpiryDates.parse("Dec 31 2026")).isNull();
    }
}
