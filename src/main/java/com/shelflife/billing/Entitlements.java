package com.shelflife.billing;

import java.time.Duration;
import java.time.Instant;

/**
 * What a store may use right now, worked out from its plan, status and trial end. Pure rules, no
 * database, so every case is unit tested. A closed store's API calls answer 402 (see
 * {@link com.shelflife.web.CurrentMerchantResolver}), and the Square sales sync skips stores without
 * {@code squareSalesSync}.
 *
 * @param open            the store can use ShelfLife at all
 * @param squareSalesSync Square sales take units off batches on their own (Store Plus, trials and
 *                        complimentary stores)
 * @param trialDaysLeft   whole days left in the trial, counting a started day as a day; 0 once it
 *                        has ended; null when the store is not on a trial
 * @param monthlyPriceCents what the plan costs a month for this many locations (at least one)
 */
public record Entitlements(boolean open, boolean squareSalesSync, Integer trialDaysLeft, long monthlyPriceCents) {

    public static final Duration TRIAL = Duration.ofDays(30);

    public static Entitlements of(Plan plan, SubscriptionStatus status, Instant trialEndsAt, Instant now,
            int locations) {
        Integer daysLeft = null;
        boolean open;
        boolean everything;
        switch (status) {
            case TRIALING -> {
                daysLeft = daysLeft(trialEndsAt, now);
                open = now.isBefore(trialEndsAt);
                everything = true;
            }
            case COMPLIMENTARY -> {
                open = true;
                everything = true;
            }
            case ACTIVE, PAST_DUE -> {
                open = true;
                everything = false;
            }
            case CANCELED -> {
                open = false;
                everything = false;
            }
            default -> throw new IllegalArgumentException("Unknown status " + status);
        }
        boolean salesSync = open && (everything || plan.includesSquareSalesSync());
        long price = plan.monthlyPriceCentsPerLocation() * Math.max(1, locations);
        return new Entitlements(open, salesSync, daysLeft, price);
    }

    private static int daysLeft(Instant trialEndsAt, Instant now) {
        if (!now.isBefore(trialEndsAt)) {
            return 0;
        }
        long seconds = Duration.between(now, trialEndsAt).toSeconds();
        long day = Duration.ofDays(1).toSeconds();
        return (int) ((seconds + day - 1) / day);
    }
}
