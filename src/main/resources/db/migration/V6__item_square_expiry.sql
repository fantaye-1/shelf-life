-- The expiry date last read from the item's "Expiration date" field in Square. When the field
-- changes, ShelfLife starts a batch for the stock that isn't in a batch yet; keeping the last value
-- makes sure each date is acted on only once.
ALTER TABLE item ADD COLUMN square_expires_on DATE;
