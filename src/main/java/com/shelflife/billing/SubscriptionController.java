package com.shelflife.billing;

import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import com.shelflife.web.CurrentMerchant;
import com.shelflife.web.NotFoundException;
import com.shelflife.web.OpenToClosedStores;
import java.time.Clock;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The calling store's plan, trial and what it may use. Read only until a billing provider is picked.
 * A closed store can still call it, so the web app can say why everything else answers 402.
 */
@RestController
@OpenToClosedStores
@RequestMapping("/api/subscription")
public class SubscriptionController {

    private final MerchantRepository merchants;
    private final LocationRepository locations;
    private final Clock clock;

    public SubscriptionController(MerchantRepository merchants, LocationRepository locations, Clock clock) {
        this.merchants = merchants;
        this.locations = locations;
        this.clock = clock;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public SubscriptionResponse get(@CurrentMerchant UUID merchantId) {
        Merchant merchant = merchants.findById(merchantId)
                .orElseThrow(() -> new NotFoundException("Merchant", merchantId));
        int locationCount = locations.findAllByMerchantIdOrderByNameAsc(merchantId).size();
        boolean trialing = merchant.getSubscriptionStatus() == SubscriptionStatus.TRIALING;
        Entitlements entitlements = merchant.entitlements(clock.instant(), locationCount);
        return new SubscriptionResponse(merchant.getPlan(), merchant.getSubscriptionStatus(),
                trialing ? merchant.getTrialEndsAt() : null, entitlements.trialDaysLeft(), entitlements.open(),
                entitlements.squareSalesSync(), locationCount, entitlements.monthlyPriceCents());
    }
}
