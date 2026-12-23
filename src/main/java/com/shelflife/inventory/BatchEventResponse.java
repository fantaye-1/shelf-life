package com.shelflife.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One entry of a batch's history as the API shows it. {@code quantity} is the units the action
 * moved, or the weight for a batch kept in weight (null for a markdown or a date fix); the two dates are only set for {@code EXPIRY_CORRECTED}.
 * {@code source} says whether someone did it in the app, the Square sync did it, or ShelfLife did it
 * on its own schedule. For Square sales and returns, {@code recordedAt} is when the Square order closed.
 */
public record BatchEventResponse(
        BatchAction action,
        BigDecimal quantity,
        LocalDate expiresOnBefore,
        LocalDate expiresOnAfter,
        Instant recordedAt,
        BatchEventSource source) {

    /** @param quantityScale the batch's {@link Batch#getQuantityScale()} */
    static BatchEventResponse of(BatchEvent event, int quantityScale) {
        return new BatchEventResponse(event.getAction(), Quantity.of(event.getQuantity(), quantityScale),
                event.getExpiresOnBefore(),
                event.getExpiresOnAfter(), event.getRecordedAt(), event.getSource());
    }
}
