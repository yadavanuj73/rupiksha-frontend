-- Short-lived transaction-bound OTP reference tracking for AEPS 1 (Fingpay) Cash Withdrawal > ₹4,000
CREATE TABLE IF NOT EXISTS fingpay_cw_otp_requests (
    id BIGSERIAL PRIMARY KEY,
    user_id UUID NOT NULL,
    merchant_txn_id VARCHAR(64) NOT NULL,
    fp_transaction_id VARCHAR(100),
    service_type VARCHAR(32) NOT NULL DEFAULT 'CASH_WITHDRAWAL',
    provider VARCHAR(32) NOT NULL DEFAULT 'fingpay',
    amount NUMERIC(12, 2) NOT NULL,
    customer_id_hash VARCHAR(64) NOT NULL,
    customer_id_masked VARCHAR(24),
    bank_iin VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    response_code VARCHAR(32),
    response_message VARCHAR(255),
    expires_at TIMESTAMP NOT NULL,
    consumed_at TIMESTAMP,
    consumed_transaction_id VARCHAR(64),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_fingpay_cw_otp_merchant_txn_id UNIQUE (merchant_txn_id),
    CONSTRAINT uk_fingpay_cw_otp_fp_txn_id UNIQUE (fp_transaction_id)
);

CREATE INDEX IF NOT EXISTS idx_fingpay_cw_otp_user_status
    ON fingpay_cw_otp_requests (user_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_fingpay_cw_otp_fp_txn
    ON fingpay_cw_otp_requests (fp_transaction_id);
