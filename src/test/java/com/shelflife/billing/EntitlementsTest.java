package com.shelflife.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EntitlementsTest {

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

    @Test
    void aTrialOpensEveryFeatureAndCountsStartedDays() {
        Entitlements e = Entitlements.of(Plan.STORE, SubscriptionStatus.TRIALING,
                NOW.plus(Duration.ofDays(29)).plusSeconds(1), NOW, 1);

        assertThat(e.open()).isTrue();
        assertThat(e.squareSalesSync()).isTrue();
        assertThat(e.trialDaysLeft()).isEqualTo(30);
    }

    @Test
    void aTrialEndingInAnHourHasOneDayLeft() {
        Entitlements e = Entitlements.of(Plan.STORE, SubscriptionStatus.TRIALING, NOW.plusSeconds(3600), NOW, 1);

        assertThat(e.open()).isTrue();
        assertThat(e.trialDaysLeft()).isEqualTo(1);
    }

    @Test
    void anEndedTrialClosesTheStore() {
        Entitlements atTheEnd = Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.TRIALING, NOW, NOW, 1);
        Entitlements after = Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.TRIALING,
                NOW.minus(Duration.ofDays(3)), NOW, 1);

        for (Entitlements e : new Entitlements[] {atTheEnd, after}) {
            assertThat(e.open()).isFalse();
            assertThat(e.squareSalesSync()).isFalse();
            assertThat(e.trialDaysLeft()).isZero();
        }
    }

    @Test
    void storePlanHasNoSalesSyncButStorePlusDoes() {
        Entitlements store = Entitlements.of(Plan.STORE, SubscriptionStatus.ACTIVE, null, NOW, 1);
        Entitlements plus = Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.ACTIVE, null, NOW, 1);

        assertThat(store.open()).isTrue();
        assertThat(store.squareSalesSync()).isFalse();
        assertThat(store.trialDaysLeft()).isNull();
        assertThat(plus.open()).isTrue();
        assertThat(plus.squareSalesSync()).isTrue();
    }

    @Test
    void pastDueKeepsWorkingWhileThePaymentIsRetried() {
        Entitlements e = Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.PAST_DUE, null, NOW, 1);

        assertThat(e.open()).isTrue();
        assertThat(e.squareSalesSync()).isTrue();
    }

    @Test
    void cancelledClosesEvenStorePlus() {
        Entitlements e = Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.CANCELED, null, NOW, 1);

        assertThat(e.open()).isFalse();
        assertThat(e.squareSalesSync()).isFalse();
    }

    @Test
    void complimentaryGetsEverythingOnAnyPlan() {
        Entitlements e = Entitlements.of(Plan.STORE, SubscriptionStatus.COMPLIMENTARY, null, NOW, 2);

        assertThat(e.open()).isTrue();
        assertThat(e.squareSalesSync()).isTrue();
        assertThat(e.trialDaysLeft()).isNull();
    }

    @Test
    void priceIsPerLocationInCentsAndAtLeastOneLocation() {
        assertThat(Entitlements.of(Plan.STORE, SubscriptionStatus.ACTIVE, null, NOW, 0).monthlyPriceCents())
                .isEqualTo(1900);
        assertThat(Entitlements.of(Plan.STORE, SubscriptionStatus.ACTIVE, null, NOW, 3).monthlyPriceCents())
                .isEqualTo(5700);
        assertThat(Entitlements.of(Plan.STORE_PLUS, SubscriptionStatus.ACTIVE, null, NOW, 2).monthlyPriceCents())
                .isEqualTo(5800);
    }
}
