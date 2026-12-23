package com.shelflife.inventory;

import com.shelflife.catalog.Item;
import com.shelflife.store.Location;
import java.math.BigDecimal;

/**
 * Takes units out of the store's point-of-sale stock (Square) as waste, so the register count
 * matches the shelf once expired stock is pulled.
 */
public interface StockRemover {

    /**
     * Removes up to {@code amount} of the item at the location as waste: pieces, or a weight in the
     * item's unit (1.25 lb) for an item sold by weight. Never removes more than the point of sale has
     * in stock. Safe to call again with the same key: the change is made once. Does nothing for items
     * or locations not linked to the point of sale.
     *
     * @return the amount actually removed; zero when nothing was
     */
    BigDecimal removeAsWaste(Item item, Location location, BigDecimal amount, String idempotencyKey);
}
