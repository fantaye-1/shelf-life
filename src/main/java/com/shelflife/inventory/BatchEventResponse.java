package com.shelflife.inventory;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One entry of a batch's history as the API shows it. {@code quantity} is the units the action
 * moved (null for a markdown or a date fix); the two dates are only set for {@code EXPIRY_CORRECTED}.
 * {@code source} says whether someone did it in the app, the Square sync did it, or ShelfLife did it
 * on its own schedule. For Square sales and returns, {@code recordedAt} is when the Square order closed.
 */
public record BatchEventResponse(
        BatchAction action,
        Integer quantity,
        LocalDate expiresOnBefore,
        LocalDate expiresOnAfter,
        Instant recordedAt,
        BatchEventSource source) {

    static BatchEventResponse of(BatchEvent event) {
        return new BatchEventResponse(event.getAction(), event.getQuantity(), event.getExpiresOnBefore(),
                event.getExpiresOnAfter(), event.getRecordedAt(), event.getSource());
    }
}
