-- V74: Performance indexes for employee-scoped transaction & member queries

CREATE INDEX IF NOT EXISTS idx_recharges_user_created ON recharges(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_bbps_user_created ON bbps_transactions(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_wallet_transfers_sender_created ON wallet_transfers(sender_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_wallet_transfers_recipient_created ON wallet_transfers(recipient_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_user_created ON transactions(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_aeps_engine_user_initiated ON aeps_transaction_engine(user_id, initiated_at DESC);
CREATE INDEX IF NOT EXISTS idx_payout_user_created ON payout_transactions(user_id, created_at DESC);
