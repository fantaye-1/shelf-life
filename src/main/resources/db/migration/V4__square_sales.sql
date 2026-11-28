-- Square sales reduce batches (M7).
-- Sales are read from Square from this moment on; NULL until the first sales sync, which starts
-- counting at that time so sales made before batches were logged don't eat into them.
ALTER TABLE merchant ADD COLUMN sales_synced_until TIMESTAMPTZ;

-- One row per Square order already applied to batches, so an order read twice (the sync reads with
-- an overlap) is never counted twice.
CREATE TABLE square_order_applied (
    merchant_id     UUID         NOT NULL REFERENCES merchant (id),
    square_order_id VARCHAR(64)  NOT NULL,
    closed_at       TIMESTAMPTZ  NOT NULL,
    applied_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (merchant_id, square_order_id)
);
