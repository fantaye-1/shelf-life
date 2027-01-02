package com.shelflife.inventory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One waste record with its batch's item, expiry date and unit cost, as the spreadsheet download
 * reads it. Not exposed as JSON. {@code quantity} is in steps of {@code quantityScale} decimals
 * (see {@link Quantity}); {@code unitCostCents} and {@code lossCents} are null when the batch had no cost.
 */
public record WasteExportRow(
        UUID itemId,
        LocalDate expiresOn,
        Integer unitCostCents,
        int quantity,
        int quantityScale,
        Long lossCents,
        Instant recordedAt) {
}
