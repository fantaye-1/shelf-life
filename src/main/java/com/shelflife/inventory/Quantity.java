package com.shelflife.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Batch quantities are stored as whole numbers of the item's smallest step: pieces for items sold
 * by the piece, or hundredths of a pound (scale 2) for an item Square sells to 0.01 lb. This class
 * turns what people type (1.25) into steps (125) and back, never through floating point.
 */
public final class Quantity {

    /** Square allows at most five decimal places for a measurement unit. */
    public static final int MAX_SCALE = 5;

    private Quantity() {
    }

    /**
     * Converts an amount like 1.25 into steps of the given scale (125 for scale 2).
     *
     * @param unit the unit's label for the error message, like "lb"; null for pieces
     * @throws IllegalArgumentException when the amount isn't positive, has more decimals than the
     *         unit allows, or is too large
     */
    public static int toSteps(BigDecimal amount, int scale, String unit) {
        Objects.requireNonNull(amount, "quantity is required");
        requireScale(scale);
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be greater than zero");
        }
        if (amount.stripTrailingZeros().scale() > scale) {
            if (scale == 0) {
                throw new IllegalArgumentException(unit == null
                        ? "quantity must be a whole number of pieces"
                        : "quantity must be a whole number of " + unit);
            }
            throw new IllegalArgumentException("quantity can have at most " + scale
                    + (scale == 1 ? " decimal place" : " decimal places") + (unit == null ? "" : " for " + unit));
        }
        try {
            return amount.movePointRight(scale).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("quantity is too large");
        }
    }

    /**
     * A stock count from the point of sale in steps of the given scale, rounded down so ShelfLife
     * never tracks more than is there. Null, zero and negative counts (Square allows overselling) are
     * 0; a count too large for a batch is cut to the most a batch can hold.
     */
    public static int stockInSteps(BigDecimal stock, int scale) {
        requireScale(scale);
        if (stock == null || stock.signum() <= 0) {
            return 0;
        }
        return stock.movePointRight(scale).setScale(0, RoundingMode.DOWN)
                .min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValueExact();
    }

    /** Steps back to an amount: 125 with scale 2 is 1.25; 3 with scale 0 is 3. Null stays null. */
    public static BigDecimal of(Integer steps, int scale) {
        requireScale(scale);
        return steps == null ? null : BigDecimal.valueOf(steps, scale);
    }

    /** For emails and logs: "1.25 lb", or just "3" for pieces. */
    public static String format(BigDecimal amount, String unit) {
        return amount.toPlainString() + (unit == null ? "" : " " + unit);
    }

    static void requireScale(int scale) {
        if (scale < 0 || scale > MAX_SCALE) {
            throw new IllegalArgumentException("quantity scale must be 0 to " + MAX_SCALE);
        }
    }
}
