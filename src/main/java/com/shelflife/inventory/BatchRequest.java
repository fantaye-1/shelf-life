package com.shelflife.inventory;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Body for logging a new batch. {@code expiresOn} is the date printed on the package (YYYY-MM-DD),
 * read as a day in the store's own time zone. {@code unitCostCents} is optional; without it the
 * dollar loss of wasted units is unknown.
 *
 * <p>{@code quantity} is in the item's own unit: whole pieces for items sold by the piece, or a
 * weight like 1.25 for an item Square sells by the pound, with no more decimals than Square allows
 * for that unit. {@code unitCostCents} is then the cost of one pound.
 */
public record BatchRequest(
        @NotNull UUID itemId,
        @NotNull UUID locationId,
        @NotNull LocalDate expiresOn,
        @NotNull @Positive BigDecimal quantity,
        @PositiveOrZero Integer unitCostCents) {
}
