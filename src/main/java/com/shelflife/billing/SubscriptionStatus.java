package com.shelflife.billing;

/** Where a store stands with paying. The billing provider (picked later) moves stores between these. */
public enum SubscriptionStatus {

    /** Free trial: every feature until the trial ends. */
    TRIALING,

    /** Paying and up to date. */
    ACTIVE,

    /** A payment failed and the provider is retrying; the store keeps working meanwhile. */
    PAST_DUE,

    /** Stopped paying or cancelled. */
    CANCELED,

    /** Never billed, such as the owner's own store. Every feature. */
    COMPLIMENTARY
}
