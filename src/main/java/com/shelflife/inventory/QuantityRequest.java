package com.shelflife.inventory;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/**
 * Body for recording units sold or thrown away from a batch: whole pieces, or a weight like 0.5
 * for a batch kept in weight (no more decimals than the batch's unit allows).
 */
public record QuantityRequest(@NotNull @Positive BigDecimal quantity) {
}
