package com.shelflife.billing;

import java.time.Instant;

public record SubscriptionResponse(
        Plan plan,
        SubscriptionStatus status,
        Instant trialEndsAt,
        Integer trialDaysLeft,
        boolean open,
        boolean squareSalesSync,
        int locations,
        long monthlyPriceCents) {
}
