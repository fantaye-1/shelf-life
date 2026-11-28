package com.shelflife.square;

import java.util.List;

/** The few Square calls ShelfLife needs. Tests swap in a fake; {@link SquareClient} calls Square. */
public interface SquareApi {

    /** The business the access token belongs to. */
    SquareMerchant merchant();

    /** All of the business's locations, active or not. */
    List<SquareLocation> locations();

    /** Every item variation in the catalog (all pages), with its item's name. */
    List<SquareVariation> variations();

    record SquareMerchant(String id, String businessName) {
    }

    record SquareLocation(String id, String name, String timezone, boolean active) {
    }

    /**
     * One sellable variation. {@code itemArchived} is true when the item is archived in Square
     * (hidden from the POS but not deleted).
     */
    record SquareVariation(String id, String itemName, String variationName, String sku, String upc,
            boolean itemArchived) {
    }
}
