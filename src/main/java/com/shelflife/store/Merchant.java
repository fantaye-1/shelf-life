package com.shelflife.store;

import com.shelflife.billing.Entitlements;
import com.shelflife.billing.Plan;
import com.shelflife.billing.SubscriptionStatus;
import com.shelflife.common.BaseEntity;
import com.shelflife.common.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/** A store owner's business: the tenant. Everything else belongs to exactly one merchant. */
@Entity
@Table(name = "merchant")
public class Merchant extends BaseEntity {

    @Column(name = "square_merchant_id", unique = true, length = 64)
    private String squareMerchantId;

    @Column(nullable = false)
    private String name;

    // Set by the Square connect flow (M6); values are already encrypted when they get here.
    @Column(name = "encrypted_access_token", length = 4096)
    private String encryptedAccessToken;

    @Column(name = "encrypted_refresh_token", length = 4096)
    private String encryptedRefreshToken;

    @Column(name = "token_expires_at")
    private Instant tokenExpiresAt;

    // Square sales up to this moment have been applied to batches (M7). Null until the first sales sync.
    @Column(name = "sales_synced_until")
    private Instant salesSyncedUntil;

    // Square sales closed before this never touch batches (M9). Set while the plan has no sales sync; null
    // for stores that always had it.
    @Column(name = "sales_counted_from")
    private Instant salesCountedFrom;

    // Plan, trial and subscription status (M9). A closed store's API calls answer 402, and Square sales
    // only move batches for stores whose plan includes it.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Plan plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "subscription_status", nullable = false, length = 16)
    private SubscriptionStatus subscriptionStatus;

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    protected Merchant() {
    }

    /** A new store starts a free trial of every feature, on the Store plan until it picks one. */
    public Merchant(String name) {
        rename(name);
        this.plan = Plan.STORE;
        startTrial(Instant.now());
    }

    /** Starts (or restarts) the free trial from {@code now}. */
    public void startTrial(Instant now) {
        this.subscriptionStatus = SubscriptionStatus.TRIALING;
        this.trialEndsAt = Objects.requireNonNull(now, "now").plus(Entitlements.TRIAL);
    }

    /**
     * Sets the plan and status, as the billing provider reports them. A store can only be put on a
     * trial through {@link #startTrial}, so a trial always has an end.
     */
    public void updateSubscription(Plan newPlan, SubscriptionStatus newStatus) {
        Objects.requireNonNull(newPlan, "plan");
        Objects.requireNonNull(newStatus, "status");
        if (newStatus == SubscriptionStatus.TRIALING && subscriptionStatus != SubscriptionStatus.TRIALING) {
            throw new IllegalArgumentException("Use startTrial to put a store on a trial");
        }
        this.plan = newPlan;
        this.subscriptionStatus = newStatus;
    }

    public void rename(String newName) {
        this.name = Text.requireNonBlank(newName, "name");
    }

    public void linkSquare(String squareMerchantId) {
        this.squareMerchantId = Text.requireNonBlank(squareMerchantId, "squareMerchantId");
    }

    public String getName() {
        return name;
    }

    public String getSquareMerchantId() {
        return squareMerchantId;
    }

    public Instant getSalesSyncedUntil() {
        return salesSyncedUntil;
    }

    /** Moves the sales cursor forward; it never goes back. */
    public void advanceSalesSyncedUntil(Instant until) {
        if (until != null && (salesSyncedUntil == null || until.isAfter(salesSyncedUntil))) {
            salesSyncedUntil = until;
        }
    }

    public Instant getSalesCountedFrom() {
        return salesCountedFrom;
    }

    /**
     * Starts counting Square sales from {@code now}: sales closed earlier never touch batches, even
     * when a later run's look-back reads them again.
     */
    public void startCountingSalesFrom(Instant now) {
        Objects.requireNonNull(now, "now");
        if (salesCountedFrom == null || now.isAfter(salesCountedFrom)) {
            salesCountedFrom = now;
        }
        advanceSalesSyncedUntil(now);
    }

    public Plan getPlan() {
        return plan;
    }

    public SubscriptionStatus getSubscriptionStatus() {
        return subscriptionStatus;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }

    /** What this store may use at {@code now}; {@code locations} only sets the monthly price. */
    public Entitlements entitlements(Instant now, int locations) {
        return Entitlements.of(plan, subscriptionStatus, trialEndsAt, now, locations);
    }

    public boolean isSquareConnected() {
        return squareMerchantId != null && encryptedAccessToken != null;
    }

    @Override
    public String toString() {
        // Never print tokens, even encrypted ones.
        return "Merchant[id=" + getId() + ", name=" + name + "]";
    }
}
