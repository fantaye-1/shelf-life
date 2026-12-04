package com.shelflife.inventory;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One entry of a batch's history as the API shows it. {@code quantity} is the units the action
 * moved (null for a markdown or a date fix); the two dates are only set for {@code EXPIRY_CORRECTED}.
 */
public record BatchEventResponse(
        BatchAction action,
        Integer quantity,
        LocalDate expiresOnBefore,
        LocalDate expiresOnAfter,
        Instant recordedAt) {

    static BatchEventResponse of(BatchEvent event) {
        return new BatchEventResponse(event.getAction(), event.getQuantity(), event.getExpiresOnBefore(),
                event.getExpiresOnAfter(), event.getRecordedAt());
    }
}
