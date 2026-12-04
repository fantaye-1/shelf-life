-- Audit log of batch changes: who logged a batch, sold from it, marked it down, emptied it, threw
-- units away or fixed its expiry date, and when. Rows are only ever added, never changed.
-- Like waste_entry, the composite foreign key keeps an event on its own store's batch.
CREATE TABLE batch_event (
    id                UUID         PRIMARY KEY,
    -- Insert order, so events written in the same instant still list in the order they happened.
    seq               BIGINT       GENERATED ALWAYS AS IDENTITY,
    merchant_id       UUID         NOT NULL REFERENCES merchant (id),
    batch_id          UUID         NOT NULL,
    action            VARCHAR(24)  NOT NULL,
    -- Units the action moved (logged, sold, sold out, wasted). NULL when it moved none.
    quantity          INTEGER,
    -- Only for EXPIRY_CORRECTED: the date before and after.
    expires_on_before DATE,
    expires_on_after  DATE,
    recorded_at       TIMESTAMPTZ  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_batch_event_batch FOREIGN KEY (merchant_id, batch_id) REFERENCES batch (merchant_id, id),
    CONSTRAINT uq_batch_event_seq UNIQUE (seq),
    CONSTRAINT ck_batch_event_action CHECK (action IN
        ('LOGGED', 'SOLD', 'MARKED_DOWN', 'SOLD_OUT', 'WASTED', 'EXPIRY_CORRECTED')),
    CONSTRAINT ck_batch_event_quantity CHECK (quantity IS NULL OR quantity > 0),
    CONSTRAINT ck_batch_event_expiry CHECK ((action = 'EXPIRY_CORRECTED')
        = (expires_on_before IS NOT NULL AND expires_on_after IS NOT NULL))
);

CREATE INDEX ix_batch_event_batch ON batch_event (merchant_id, batch_id, seq);
