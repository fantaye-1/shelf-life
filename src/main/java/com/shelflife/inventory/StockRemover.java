package com.shelflife.inventory;

import com.shelflife.catalog.Item;
import com.shelflife.store.Location;

/**
 * Takes units out of the store's point-of-sale stock (Square) as waste, so the register count
 * matches the shelf once expired stock is pulled.
 */
public interface StockRemover {

    /**
     * Removes up to {@code quantity} units of the item at the location as waste. Never removes more
     * than the point of sale has in stock. Safe to call again with the same key: the change is made
     * once. Does nothing for items or locations not linked to the point of sale.
     *
     * @return the units actually removed
     */
    int removeAsWaste(Item item, Location location, int quantity, String idempotencyKey);
}
