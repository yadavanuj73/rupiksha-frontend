-- Secondary PG Wallet (Payment Gateway Wallet) system
-- Strictly separate from Main Wallet (wallets / wallet_entries).
-- PG Wallet balance can never be negative and can only be credited via verified Razorpay Add Money or source-aware service refunds.

CREATE TABLE IF NOT EXISTS pg_wallets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    balance NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (balance >= 0),
    locked_balance NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (locked_balance >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS pg_wallet_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pg_wallet_id UUID NOT NULL REFERENCES pg_wallets(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_type VARCHAR(20) NOT NULL CHECK (entry_type IN ('CREDIT', 'DEBIT', 'REVERSAL')),
    transaction_source VARCHAR(50) NOT NULL CHECK (transaction_source IN ('RAZORPAY_ADD_MONEY', 'SERVICE_DEBIT', 'SERVICE_REFUND')),
    amount NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    opening_balance NUMERIC(18,2) NOT NULL CHECK (opening_balance >= 0),
    closing_balance NUMERIC(18,2) NOT NULL CHECK (closing_balance >= 0),
    reference_id VARCHAR(64) NOT NULL UNIQUE,
    linked_business_txn_ref VARCHAR(128),
    linked_original_entry_id UUID REFERENCES pg_wallet_entries(id),
    razorpay_order_id VARCHAR(100),
    razorpay_payment_id VARCHAR(100),
    status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    description VARCHAR(255) NOT NULL,
    idempotency_key VARCHAR(255) NOT NULL UNIQUE,
    ip_address VARCHAR(45),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pg_wallet_entries_user_created ON pg_wallet_entries(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_wallet_entries_wallet_created ON pg_wallet_entries(pg_wallet_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_wallet_entries_biz_ref ON pg_wallet_entries(linked_business_txn_ref);
CREATE INDEX IF NOT EXISTS idx_pg_wallet_entries_rzp_order ON pg_wallet_entries(razorpay_order_id);

CREATE TABLE IF NOT EXISTS pg_wallet_add_money_orders (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    internal_ref VARCHAR(64) NOT NULL UNIQUE,
    razorpay_order_id VARCHAR(100) NOT NULL UNIQUE,
    razorpay_payment_id VARCHAR(100) UNIQUE,
    razorpay_signature VARCHAR(255),
    amount NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    failure_reason TEXT,
    pg_wallet_entry_id UUID REFERENCES pg_wallet_entries(id),
    ip_address VARCHAR(45),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_pg_add_money_user_created ON pg_wallet_add_money_orders(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pg_add_money_status ON pg_wallet_add_money_orders(status);

CREATE TABLE IF NOT EXISTS wallet_split_allocations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    business_txn_ref VARCHAR(128) NOT NULL UNIQUE,
    service_name VARCHAR(50) NOT NULL,
    transaction_context VARCHAR(50) NOT NULL,
    total_amount NUMERIC(18,2) NOT NULL CHECK (total_amount > 0),
    main_wallet_debited NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (main_wallet_debited >= 0),
    pg_wallet_debited NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (pg_wallet_debited >= 0),
    main_wallet_refunded NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (main_wallet_refunded >= 0),
    pg_wallet_refunded NUMERIC(18,2) NOT NULL DEFAULT 0.00 CHECK (pg_wallet_refunded >= 0),
    main_wallet_entry_ref VARCHAR(64),
    pg_wallet_entry_ref VARCHAR(64),
    status VARCHAR(30) NOT NULL DEFAULT 'DEBITED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_split_sum CHECK (main_wallet_debited + pg_wallet_debited = total_amount),
    CONSTRAINT chk_main_refund_cap CHECK (main_wallet_refunded <= main_wallet_debited),
    CONSTRAINT chk_pg_refund_cap CHECK (pg_wallet_refunded <= pg_wallet_debited)
);

CREATE INDEX IF NOT EXISTS idx_wallet_split_user_created ON wallet_split_allocations(user_id, created_at DESC);
