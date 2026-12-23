package com.shelflife.square;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The few Square calls ShelfLife needs. Tests swap in a fake; {@link SquareClient} calls Square. */
public interface SquareApi {

    /** The business the access token belongs to. */
    SquareMerchant merchant();

    /** All of the business's locations, active or not. */
    List<SquareLocation> locations();

    /** Every item variation in the catalog (all pages), with its item's name. */
    List<SquareVariation> variations();

    /**
     * Makes sure the store's Square items have an "Expiration date" field the owner can fill in on
     * the Square Dashboard. Adds it the first time; does nothing once it exists.
     */
    void ensureExpiryField();

    /**
     * Units in stock at one Square location, by variation id. Variations Square doesn't track stock
     * for are left out.
     */
    Map<String, BigDecimal> inStock(Collection<String> variationIds, String squareLocationId);

    /**
     * Moves units (or weight, like 1.25 lb) of a variation at one Square location from in stock to
     * waste. Square makes the change once per idempotency key, so repeating a call is safe.
     */
    void recordWaste(String variationId, String squareLocationId, BigDecimal quantity, String idempotencyKey,
            Instant occurredAt);

    /**
     * Completed orders at these Square locations that closed at or after {@code closedFrom}, oldest
     * first (all pages).
     */
    List<SquareOrder> completedOrders(Collection<String> squareLocationIds, Instant closedFrom);

    record SquareMerchant(String id, String businessName) {
    }

    record SquareLocation(String id, String name, String timezone, boolean active) {
    }

    /**
     * One sellable variation. {@code itemArchived} is true when the item is archived in Square
     * (hidden from the POS but not deleted). {@code expiresOn} is the text in the item's
     * "Expiration date" field, as typed; null when empty. {@code unitCostCents} is the variation's
     * default unit cost in Square (from its vendor), in cents; null when Square has none.
     * {@code measure} is the unit it is sold by when sold by weight or another measure; null when
     * sold by the piece.
     */
    record SquareVariation(String id, String itemName, String variationName, String sku, String upc,
            boolean itemArchived, String expiresOn, Integer unitCostCents, Measure measure) {

        /** A variation sold by the piece. */
        SquareVariation(String id, String itemName, String variationName, String sku, String upc,
                boolean itemArchived, String expiresOn, Integer unitCostCents) {
            this(id, itemName, variationName, sku, upc, itemArchived, expiresOn, unitCostCents, null);
        }

        /** A variation whose item has no expiration date and no unit cost in Square. */
        SquareVariation(String id, String itemName, String variationName, String sku, String upc,
                boolean itemArchived) {
            this(id, itemName, variationName, sku, upc, itemArchived, null, null);
        }

        /** A variation with no unit cost in Square. */
        SquareVariation(String id, String itemName, String variationName, String sku, String upc,
                boolean itemArchived, String expiresOn) {
            this(id, itemName, variationName, sku, upc, itemArchived, expiresOn, null);
        }
    }

    /**
     * A unit Square sells by, such as "lb" or "kg", and how many decimal places a sale may have
     * (Square's precision, 0 to 5).
     */
    record Measure(String unit, int precision) {
    }

    /**
     * A completed order. Line items without a catalog variation (custom amounts) have a null id.
     * {@code returns} lists items a customer brought back; Square puts a return (refund or exchange)
     * on a new order of its own.
     */
    record SquareOrder(String id, String locationId, Instant closedAt, List<SquareLineItem> lineItems,
            List<SquareReturnLine> returns) {

        /** An order with sales only. */
        SquareOrder(String id, String locationId, Instant closedAt, List<SquareLineItem> lineItems) {
            this(id, locationId, closedAt, lineItems, List.of());
        }
    }

    /**
     * One sold line. {@code uid} identifies the line within its order, so a later return can point
     * back at it. Quantity is a decimal: items sold by weight can have fractions.
     */
    record SquareLineItem(String uid, String variationId, BigDecimal quantity) {

        /** A line without a uid; a return can't point back at it. */
        SquareLineItem(String variationId, BigDecimal quantity) {
            this(null, variationId, quantity);
        }
    }

    /** One returned line: which order and line it was sold on, and how much came back. */
    record SquareReturnLine(String sourceOrderId, String sourceLineUid, String variationId, BigDecimal quantity) {
    }
}
