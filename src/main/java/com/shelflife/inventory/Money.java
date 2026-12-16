package com.shelflife.inventory;

/** Money is always whole cents in a long or int; this class never uses floating point. */
public final class Money {

    private Money() {
    }

    /** unit cost x quantity, failing loudly instead of silently overflowing. */
    public static long times(int unitCents, int quantity) {
        if (unitCents < 0 || quantity < 0) {
            throw new IllegalArgumentException("Cents and quantity must not be negative");
        }
        return Math.multiplyExact((long) unitCents, (long) quantity);
    }

    /**
     * Cost of a quantity kept in steps of {@code scale} decimals, from the cost of one whole unit:
     * $5.99 a pound for 125 steps of 0.01 lb is 748.75 cents, rounded half up to 749. With scale 0
     * this is {@link #times(int, int)}.
     */
    public static long times(int unitCents, int quantity, int scale) {
        Quantity.requireScale(scale);
        long raw = times(unitCents, quantity);
        if (scale == 0) {
            return raw;
        }
        long divisor = 1;
        for (int i = 0; i < scale; i++) {
            divisor *= 10;
        }
        return Math.addExact(raw, divisor / 2) / divisor;
    }

    /** Formats cents as dollars for logs and emails, e.g. 1234 -> "$12.34". */
    public static String format(long cents) {
        String sign = cents < 0 ? "-" : "";
        long abs = Math.absExact(cents);
        return String.format("%s$%d.%02d", sign, abs / 100, abs % 100);
    }
}
