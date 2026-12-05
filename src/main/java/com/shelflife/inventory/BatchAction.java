package com.shelflife.inventory;

/** What happened to a batch, as kept in its history. */
public enum BatchAction {
    LOGGED,
    SOLD,
    MARKED_DOWN,
    SOLD_OUT,
    WASTED,
    EXPIRY_CORRECTED,
    /** Units a customer returned in Square, put back on the batch. */
    RETURNED
}
