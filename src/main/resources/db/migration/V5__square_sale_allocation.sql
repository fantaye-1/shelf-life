-- Returns put units back on the batches the sale took them from (M7 slice 2).
-- One row per (Square sale line, batch) the sale took units from. A later return of that line
-- puts units back on these batches, never more than the sale took from each.
CREATE TABLE square_sale_allocation (
    merchant_id       UUID         NOT NULL REFERENCES merchant (id),
    square_order_id   VARCHAR(64)  NOT NULL,
    square_line_uid   VARCHAR(64)  NOT NULL,
    batch_id          UUID         NOT NULL,
    quantity          INTEGER      NOT NULL,
    quantity_returned INTEGER      NOT NULL DEFAULT 0,
    PRIMARY KEY (merchant_id, square_order_id, square_line_uid, batch_id),
    CONSTRAINT fk_sale_allocation_batch FOREIGN KEY (merchant_id, batch_id) REFERENCES batch (merchant_id, id),
    CONSTRAINT ck_sale_allocation_quantity CHECK (quantity > 0),
    CONSTRAINT ck_sale_allocation_returned CHECK (quantity_returned BETWEEN 0 AND quantity)
);
