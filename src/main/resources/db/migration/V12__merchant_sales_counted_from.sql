-- Square sales closed before this moment never touch batches (M9). Set when counting starts and on every
-- sales-sync run while the store's plan has no sales sync, so the sync's look-back overlap can't pick up
-- sales made before counting started or while it was off. NULL for stores that started counting before
-- this column existed (Zmarket23): their sales keep counting exactly as before.
ALTER TABLE merchant ADD COLUMN sales_counted_from TIMESTAMPTZ;
