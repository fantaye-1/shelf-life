package com.shelflife.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One open batch on the expiring-soon list, with the item's name so a screen or email can show it
 * without another lookup. {@code valueAtRiskCents} is what the units still on the shelf cost the
 * store; it is null when the batch has no unit cost. {@code quantityRemaining} is pieces, or a
 * weight in {@code measureUnit} (like 1.25 lb) for an item sold by weight; {@code measureUnit} is
 * null for pieces. {@code quantityScale} is how many decimal places this batch's quantities can have
 * (2 means 0.01 lb; 0 means whole numbers only).
 */
public record ExpiringBatch(
        UUID batchId,
        UUID itemId,
        String itemName,
        String sku,
        LocalDate expiresOn,
        long daysUntilExpiry,
        ExpiryWindow window,
        BigDecimal quantityRemaining,
        String measureUnit,
        int quantityScale,
        Integer unitCostCents,
        Long valueAtRiskCents,
        BatchStatus status) {

    static ExpiringBatch of(Batch batch, String itemName, String sku, String measureUnit, LocalDate storeToday) {
        long days = batch.daysUntilExpiry(storeToday);
        return new ExpiringBatch(batch.getId(), batch.getItemId(), itemName, sku, batch.getExpiresOn(), days,
                ExpiryWindow.of(days), batch.amount(batch.getQuantityRemaining()), measureUnit,
                batch.getQuantityScale(), batch.getUnitCostCents(), batch.costOf(batch.getQuantityRemaining()), batch.getStatus());
    }
}
