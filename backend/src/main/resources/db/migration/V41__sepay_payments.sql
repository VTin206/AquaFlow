-- SePay: mã thanh toán theo đơn và nhật ký webhook để ghi nhận chuyển khoản tự động đúng một lần.

-- Phiếu thu do SePay ghi không có nhân viên ghi nhận.
ALTER TABLE payments ALTER COLUMN recorded_by DROP NOT NULL;

-- transfer_content là mã thanh toán khách ghi vào nội dung chuyển khoản; mỗi đơn chỉ có một mã đang chờ.
CREATE UNIQUE INDEX uq_qr_payment_requests_content ON qr_payment_requests(transfer_content);
CREATE UNIQUE INDEX uq_qr_payment_requests_pending_order ON qr_payment_requests(order_id) WHERE status = 'PENDING';

CREATE TABLE sepay_transactions (
    id BIGSERIAL PRIMARY KEY,
    sepay_id BIGINT NOT NULL,
    gateway VARCHAR(100),
    transaction_date VARCHAR(40),
    account_number VARCHAR(50),
    transfer_type VARCHAR(10),
    amount NUMERIC(14, 2) NOT NULL,
    content TEXT,
    reference_code VARCHAR(100),
    payment_code VARCHAR(40),
    qr_request_id BIGINT REFERENCES qr_payment_requests(id),
    order_id BIGINT REFERENCES orders(id),
    payment_id BIGINT REFERENCES payments(id),
    result VARCHAR(20) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_sepay_transactions_sepay_id UNIQUE (sepay_id),
    CONSTRAINT chk_sepay_transactions_result CHECK (result IN
        ('MATCHED', 'UNMATCHED', 'UNDERPAID', 'OVERPAID', 'WRONG_ACCOUNT', 'OUTGOING', 'ORDER_CLOSED')),
    CONSTRAINT chk_sepay_transactions_matched CHECK ((result = 'MATCHED') = (payment_id IS NOT NULL))
);
CREATE INDEX idx_sepay_transactions_review ON sepay_transactions(result, received_at DESC);
