-- Square sales closed before this moment never touch batches (M9). Set on every sales-sync run while the
-- store's plan has no sales sync, so the sync's 15-minute look-back can't pick up sales made while it was off
-- once the store moves to a plan with it. NULL for stores that have always had sales sync (Zmarket23):
-- their sales keep counting exactly as before.
ALTER TABLE merchant ADD COLUMN sales_counted_from TIMESTAMPTZ;
