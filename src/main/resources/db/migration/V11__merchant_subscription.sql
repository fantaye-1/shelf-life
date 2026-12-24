-- Plans, trial and subscription status (M9, code only: no billing provider yet).
--   plan                 the plan the store is on or will pay for: STORE ($19) or STORE_PLUS ($29) a location
--   subscription_status  TRIALING, ACTIVE, PAST_DUE, CANCELED, or COMPLIMENTARY (never billed)
--   trial_ends_at        when the free trial ends; only read while TRIALING
-- Stores that exist before this migration are the owner's own (Zmarket23), so they are COMPLIMENTARY.
-- The defaults below fill those rows; new rows from the app always set all three.
ALTER TABLE merchant ADD COLUMN plan                VARCHAR(16) NOT NULL DEFAULT 'STORE';
ALTER TABLE merchant ADD COLUMN subscription_status VARCHAR(16) NOT NULL DEFAULT 'COMPLIMENTARY';
ALTER TABLE merchant ADD COLUMN trial_ends_at       TIMESTAMPTZ;

-- From now on a store added any other way than the app (a script, a restore check) starts a 30-day trial,
-- the same as the app does.
ALTER TABLE merchant ALTER COLUMN subscription_status SET DEFAULT 'TRIALING';
ALTER TABLE merchant ALTER COLUMN trial_ends_at SET DEFAULT now() + INTERVAL '30 days';

ALTER TABLE merchant ADD CONSTRAINT ck_merchant_plan CHECK (plan IN ('STORE', 'STORE_PLUS'));
ALTER TABLE merchant ADD CONSTRAINT ck_merchant_subscription_status CHECK (
    subscription_status IN ('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED', 'COMPLIMENTARY'));
ALTER TABLE merchant ADD CONSTRAINT ck_merchant_trial CHECK (
    subscription_status <> 'TRIALING' OR trial_ends_at IS NOT NULL);
