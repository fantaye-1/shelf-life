package com.shelflife.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One waste record as the API shows it. {@code quantity} is pieces, or a weight like 0.75 for a
 * batch kept in weight. {@code lossCents} is null when the batch had no unit cost.
 */
public record WasteResponse(
        UUID id,
        UUID batchId,
        BigDecimal quantity,
        Long lossCents,
        Instant recordedAt) {

    static WasteResponse of(WasteEntry entry) {
        return new WasteResponse(entry.getId(), entry.getBatchId(),
                Quantity.of(entry.getQuantity(), entry.getQuantityScale()),
                entry.getLossCents(), entry.getRecordedAt());
    }
}
