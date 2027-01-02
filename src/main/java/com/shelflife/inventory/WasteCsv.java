package com.shelflife.inventory;

import com.shelflife.catalog.Item;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Writes a store's waste records as a CSV spreadsheet (RFC 4180: comma separated, CRLF line ends,
 * quotes doubled), one row per thing thrown away, for the owner's bookkeeping. Kept free of Spring
 * and the database so it is easy to test.
 *
 * <ul>
 *   <li>Dates and times are on the store's own clock, never the server's.</li>
 *   <li>Money is plain dollars like {@code 12.50} so a spreadsheet can add it up; a blank loss
 *       means the batch had no cost (unknown), never $0.</li>
 *   <li>Text that a spreadsheet would run as a formula (starting with {@code = + - @}, a tab or a
 *       carriage return) is prefixed with {@code '}, so an item name can't become a formula.</li>
 *   <li>The file starts with a UTF-8 byte order mark so Excel shows names like "Café" correctly.</li>
 * </ul>
 */
final class WasteCsv {

    static final String HEADER = "Date,Time,Item,SKU,Barcode,Expires on,Quantity,Unit,Unit cost,Loss";
    static final String BOM = "\uFEFF";
    static final String REMOVED_ITEM = "Removed item";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private WasteCsv() {
    }

    static String write(List<WasteExportRow> rows, Map<UUID, Item> itemsById, ZoneId zone) {
        StringBuilder out = new StringBuilder(BOM).append(HEADER).append("\r\n");
        for (WasteExportRow row : rows) {
            Item item = itemsById.get(row.itemId());
            ZonedDateTime at = row.recordedAt().atZone(zone);
            String unit = item == null || item.getMeasureUnit() == null ? "pieces" : item.getMeasureUnit();
            String[] cells = {
                DATE.format(at),
                TIME.format(at),
                item == null ? REMOVED_ITEM : item.getName(),
                item == null ? null : item.getSku(),
                item == null ? null : item.getGtin(),
                DATE.format(row.expiresOn()),
                Quantity.of(row.quantity(), row.quantityScale()).toPlainString(),
                unit,
                row.unitCostCents() == null ? null : dollars(row.unitCostCents()),
                row.lossCents() == null ? null : dollars(row.lossCents()),
            };
            for (int i = 0; i < cells.length; i++) {
                if (i > 0) {
                    out.append(',');
                }
                out.append(cell(cells[i]));
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    /** 1250 -> "12.50". Losses and costs are never negative. */
    static String dollars(long cents) {
        if (cents < 0) {
            throw new IllegalArgumentException("cents must not be negative");
        }
        return String.format("%d.%02d", cents / 100, cents % 100);
    }

    /** One CSV cell: formula-safe, and quoted when it holds a comma, quote or line break. Null is blank. */
    static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String safe = value;
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            safe = "'" + value;
        }
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0
                || safe.indexOf('\r') >= 0) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }
}
