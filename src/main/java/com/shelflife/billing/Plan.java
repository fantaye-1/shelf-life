package com.shelflife.billing;

/** What a store pays for, per location per month. Prices are integer cents, never floating point. */
public enum Plan {

    /** Expiry tracking, alerts and the waste report. */
    STORE(1900, false),

    /** Everything in Store, plus batches that go down on their own from Square sales. */
    STORE_PLUS(2900, true);

    private final long monthlyPriceCentsPerLocation;
    private final boolean squareSalesSync;

    Plan(long monthlyPriceCentsPerLocation, boolean squareSalesSync) {
        this.monthlyPriceCentsPerLocation = monthlyPriceCentsPerLocation;
        this.squareSalesSync = squareSalesSync;
    }

    public long monthlyPriceCentsPerLocation() {
        return monthlyPriceCentsPerLocation;
    }

    public boolean includesSquareSalesSync() {
        return squareSalesSync;
    }
}
