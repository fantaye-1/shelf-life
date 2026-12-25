package com.shelflife.square;

/** Square told us that a connected store completed an order; {@link SquareSyncScheduler} runs the sales sync. */
record SquareOrdersChanged(String squareMerchantId) {
}
