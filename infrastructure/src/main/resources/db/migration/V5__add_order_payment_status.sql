-- V5__add_order_payment_status.sql
-- Track payment confirmation separately from order acceptance.
-- Payment success moves payment_status to PAID without automatically setting orders.status to ACCEPTED.

ALTER TABLE orders
    ADD COLUMN payment_status VARCHAR(32) NOT NULL DEFAULT 'AWAITING_PAYMENT',
    ADD COLUMN paid_at TIMESTAMPTZ;

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_payment_status CHECK (
        payment_status IN ('AWAITING_PAYMENT', 'PAID', 'FAILED', 'REFUNDED')
    );

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_paid_at_consistency CHECK (
        (payment_status = 'PAID' AND paid_at IS NOT NULL)
        OR (payment_status <> 'PAID' AND paid_at IS NULL)
    );

CREATE INDEX idx_orders_payment_status ON orders (payment_status);
