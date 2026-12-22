-- Plans, trial and subscription status (M9, code only: no billing provider yet).
--   plan                 the plan the store is on or will pay for: STORE ($19) or STORE_PLUS ($29) a location
--   subscription_status  TRIALING, ACTIVE, PAST_DUE, CANCELED, or COMPLIMENTARY (never billed)
--   trial_ends_at        when the free trial ends; only read while TRIALING
-- Stores that exist before this migration are the owner's own (Zmarket23), so they are COMPLIMENTARY.
ALTER TABLE merchant ADD COLUMN plan                VARCHAR(16) NOT NULL DEFAULT 'STORE';
ALTER TABLE merchant ADD COLUMN subscription_status VARCHAR(16) NOT NULL DEFAULT 'COMPLIMENTARY';
ALTER TABLE merchant ADD COLUMN trial_ends_at       TIMESTAMPTZ;

ALTER TABLE merchant ALTER COLUMN plan DROP DEFAULT;
ALTER TABLE merchant ALTER COLUMN subscription_status DROP DEFAULT;

ALTER TABLE merchant ADD CONSTRAINT ck_merchant_plan CHECK (plan IN ('STORE', 'STORE_PLUS'));
ALTER TABLE merchant ADD CONSTRAINT ck_merchant_subscription_status CHECK (
    subscription_status IN ('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED', 'COMPLIMENTARY'));
ALTER TABLE merchant ADD CONSTRAINT ck_merchant_trial CHECK (
    subscription_status <> 'TRIALING' OR trial_ends_at IS NOT NULL);
