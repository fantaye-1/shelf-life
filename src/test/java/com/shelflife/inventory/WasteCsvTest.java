package com.shelflife.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shelflife.catalog.Item;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WasteCsvTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final UUID MERCHANT = UUID.randomUUID();
    private static final UUID MILK = UUID.randomUUID();
    private static final UUID BEEF = UUID.randomUUID();
    private static final UUID GONE = UUID.randomUUID();

    private static Map<UUID, Item> items() {
        Item milk = new Item(MERCHANT, "Whole milk, 1 gal");
        milk.changeSku("MILK-1");
        milk.changeGtin("036000291452");
        Item beef = new Item(MERCHANT, "Ground beef");
        beef.sellBy("lb", 2);
        return Map.of(MILK, milk, BEEF, beef);
    }

    private static WasteExportRow row(UUID item, Integer unitCost, int quantity, int scale, Long loss, String at) {
        return new WasteExportRow(item, LocalDate.of(2026, 10, 30), unitCost, quantity, scale, loss,
                Instant.parse(at));
    }

    private static List<String> lines(String csv) {
        assertThat(csv).startsWith(WasteCsv.BOM);
        assertThat(csv).endsWith("\r\n");
        return List.of(csv.substring(1).split("\r\n"));
    }

    @Test
    void writesOneRowPerRecordOnTheStoresClock() {
        String csv = WasteCsv.write(List.of(
                // 11:30 PM Oct 31 in New York, already November in UTC.
                row(MILK, 250, 2, 0, 500L, "2026-11-01T03:30:00Z"),
                row(BEEF, 699, 125, 2, 874L, "2026-11-02T15:05:00Z")), items(), NEW_YORK);

        assertThat(lines(csv)).containsExactly(
                WasteCsv.HEADER,
                "2026-10-31,23:30,\"Whole milk, 1 gal\",MILK-1,036000291452,2026-10-30,2,pieces,2.50,5.00",
                "2026-11-02,10:05,Ground beef,,,2026-10-30,1.25,lb,6.99,8.74");
    }

    @Test
    void unknownCostIsBlankNeverZeroAndARemovedItemIsNamed() {
        String csv = WasteCsv.write(List.of(row(GONE, null, 3, 0, null, "2026-11-10T17:00:00Z")),
                items(), NEW_YORK);

        assertThat(lines(csv)).containsExactly(WasteCsv.HEADER,
                "2026-11-10,12:00,Removed item,,,2026-10-30,3,pieces,,");
    }

    @Test
    void noRecordsGiveJustTheHeader() {
        assertThat(WasteCsv.write(List.of(), Map.of(), NEW_YORK)).isEqualTo(WasteCsv.BOM + WasteCsv.HEADER + "\r\n");
    }

    @Test
    void cellsAreQuotedAndCannotBecomeFormulas() {
        assertThat(WasteCsv.cell(null)).isEmpty();
        assertThat(WasteCsv.cell("Injera")).isEqualTo("Injera");
        assertThat(WasteCsv.cell("Milk, 2%")).isEqualTo("\"Milk, 2%\"");
        assertThat(WasteCsv.cell("12\" sub")).isEqualTo("\"12\"\" sub\"");
        assertThat(WasteCsv.cell("two\nlines")).isEqualTo("\"two\nlines\"");
        assertThat(WasteCsv.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(WasteCsv.cell("+1")).isEqualTo("'+1");
        assertThat(WasteCsv.cell("-5")).isEqualTo("'-5");
        assertThat(WasteCsv.cell("@sum")).isEqualTo("'@sum");
    }

    @Test
    void dollarsArePlainNumbers() {
        assertThat(WasteCsv.dollars(0)).isEqualTo("0.00");
        assertThat(WasteCsv.dollars(7)).isEqualTo("0.07");
        assertThat(WasteCsv.dollars(123456)).isEqualTo("1234.56");
        assertThatThrownBy(() -> WasteCsv.dollars(-1)).isInstanceOf(IllegalArgumentException.class);
    }
}
