-- Batches of items sold by weight or another measure are kept in that unit's smallest step.
-- quantity_* and waste_entry.quantity stay whole numbers; quantity_scale says how many of their
-- digits are decimals: 0 = pieces (or whole units), 2 = hundredths, so 125 with scale 2 is 1.25 lb.
-- The scale is copied from the item when the batch is logged and never changes, so a later change
-- to the item in Square can't reinterpret stock that is already on the shelf.
-- unit_cost_cents is then the cost of one whole unit (one lb), not of one step.
ALTER TABLE batch ADD COLUMN quantity_scale INTEGER NOT NULL DEFAULT 0;
ALTER TABLE batch ADD CONSTRAINT ck_batch_quantity_scale CHECK (quantity_scale BETWEEN 0 AND 5);

-- Each waste record keeps its batch's scale so it can be read without loading the batch.
ALTER TABLE waste_entry ADD COLUMN quantity_scale INTEGER NOT NULL DEFAULT 0;
ALTER TABLE waste_entry ADD CONSTRAINT ck_waste_quantity_scale CHECK (quantity_scale BETWEEN 0 AND 5);
