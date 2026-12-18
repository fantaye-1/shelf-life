package com.shelflife.catalog;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code measureUnit} is Square's unit (like "lb") for items sold by weight, and {@code measurePrecision}
 * how many decimal places it allows (2 means 0.01 lb); both are null for items sold by the piece.
 */
public record ItemResponse(
        UUID id,
        String name,
        String sku,
        String gtin,
        String squareVariationId,
        String measureUnit,
        Integer measurePrecision,
        Instant createdAt) {

    static ItemResponse of(Item item) {
        return new ItemResponse(item.getId(), item.getName(), item.getSku(), item.getGtin(),
                item.getSquareVariationId(), item.getMeasureUnit(), item.getMeasurePrecision(), item.getCreatedAt());
    }
}
