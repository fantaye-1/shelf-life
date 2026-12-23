package com.shelflife.square;

/** Square told us that a connected store's catalog changed; {@link SquareSyncScheduler} reads it again. */
record SquareCatalogChanged(String squareMerchantId) {
}
