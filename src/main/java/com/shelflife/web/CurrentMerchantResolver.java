package com.shelflife.web;

import com.shelflife.billing.SubscriptionStatus;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Resolves {@link CurrentMerchant} parameters. Temporary: trusts a request header until app login (M8),
 * so the API must not be exposed publicly before then.
 *
 * <p>It is also where a closed store (trial ended, or cancelled) is stopped: every call that needs the
 * caller's store answers 402, except those marked {@link OpenToClosedStores}. Nothing is deleted, so
 * the store's data is all there again once it picks a plan.
 */
@Component
public class CurrentMerchantResolver implements HandlerMethodArgumentResolver {

    public static final String HEADER = "X-Merchant-Id";

    static final String TRIAL_ENDED = "Your free trial of ShelfLife has ended. Pick a plan to keep using it; "
            + "your batches and history are kept.";
    static final String CANCELLED = "This store's ShelfLife subscription has ended. Renew it to keep using "
            + "ShelfLife; your batches and history are kept.";

    private final MerchantRepository merchants;
    private final Clock clock;

    public CurrentMerchantResolver(MerchantRepository merchants, Clock clock) {
        this.merchants = merchants;
        this.clock = clock;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentMerchant.class)
                && UUID.class.equals(parameter.getParameterType());
    }

    @Override
    public UUID resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        String raw = webRequest.getHeader(HEADER);
        if (raw == null || raw.isBlank()) {
            throw new UnknownMerchantException("Missing " + HEADER + " header");
        }
        UUID id;
        try {
            id = UUID.fromString(raw.strip());
        } catch (IllegalArgumentException e) {
            throw new UnknownMerchantException(HEADER + " is not a valid id");
        }
        Merchant merchant = merchants.findById(id)
                .orElseThrow(() -> new UnknownMerchantException("Unknown merchant"));
        if (!openToClosedStores(parameter) && !merchant.entitlements(clock.instant(), 1).open()) {
            throw new StoreClosedException(
                    merchant.getSubscriptionStatus() == SubscriptionStatus.TRIALING ? TRIAL_ENDED : CANCELLED);
        }
        return id;
    }

    private static boolean openToClosedStores(MethodParameter parameter) {
        return parameter.hasMethodAnnotation(OpenToClosedStores.class)
                || parameter.getContainingClass().isAnnotationPresent(OpenToClosedStores.class);
    }
}
