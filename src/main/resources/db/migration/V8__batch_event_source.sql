-- The batch audit log also keeps changes ShelfLife made on its own: sales and returns read from
-- Square, batches started from a Square expiration date, and expired stock pulled each morning.
-- `source` says where a change came from:
--   APP     someone did it in the ShelfLife web app or API
--   SQUARE  the Square sync did it (a sale, a return, a batch from a Square expiration date)
--   AUTO    ShelfLife did it on its own schedule (expired stock pulled in the morning)
-- Rows written before this migration were all made through the app or the morning pull; they are
-- kept as APP because the two can't be told apart afterwards.
ALTER TABLE batch_event ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'APP';
ALTER TABLE batch_event ALTER COLUMN source DROP DEFAULT;
ALTER TABLE batch_event ADD CONSTRAINT ck_batch_event_source CHECK (source IN ('APP', 'SQUARE', 'AUTO'));

-- A Square return puts units back on a batch.
ALTER TABLE batch_event DROP CONSTRAINT ck_batch_event_action;
ALTER TABLE batch_event ADD CONSTRAINT ck_batch_event_action CHECK (action IN
    ('LOGGED', 'SOLD', 'MARKED_DOWN', 'SOLD_OUT', 'WASTED', 'EXPIRY_CORRECTED', 'RETURNED'));
