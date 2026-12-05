package com.shelflife.inventory;

/** Where a change to a batch came from, as kept in its history. */
public enum BatchEventSource {
    /** Someone did it in the ShelfLife web app or API. */
    APP,
    /** The Square sync did it: a sale, a return, or a batch started from a Square expiration date. */
    SQUARE,
    /** ShelfLife did it on its own schedule, such as pulling expired stock in the morning. */
    AUTO
}
