-- The App Store subscriptions bought in the native iOS/macOS app, one row per subscription
-- (Apple's original transaction id), written by the billing service. Mirrors
-- backend/core/database/src/main/sqldelight/io/writeopia/sql/AppStoreSubscription.sq.
-- user_entity.account_type stays the one source of truth for premium.
--
-- Run (DB migrate > migrate) BEFORE rolling out the billing service that reads it: that
-- service decides premium from billing_customer, google_play_subscription AND this table, also
-- for Stripe and Google Play events.

CREATE TABLE IF NOT EXISTS app_store_subscription (
  original_transaction_id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  product_id TEXT NOT NULL,
  status TEXT NOT NULL,
  expires_at BIGINT,
  auto_renew BOOLEAN NOT NULL DEFAULT TRUE,
  environment TEXT NOT NULL DEFAULT 'Production',
  premium_granted BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  observed_at BIGINT NOT NULL DEFAULT 0,
  reconciled_at BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_app_store_subscription_user_id ON app_store_subscription(user_id);
