package com.shelflife.inventory;

import java.time.Instant;
import java.util.UUID;

/**
 * One waste record with the item it came from, as the waste report reads it. Not exposed by the API.
 * {@code quantity} is in steps of {@code quantityScale} decimals (see {@link Quantity}).
 */
public record WastedUnits(UUID itemId, int quantity, int quantityScale, Long lossCents, Instant recordedAt) {

    /** Convenience for pieces. */
    public WastedUnits(UUID itemId, int quantity, Long lossCents, Instant recordedAt) {
        this(itemId, quantity, 0, lossCents, recordedAt);
    }
}
