ALTER TABLE orders DROP CONSTRAINT ck_orders_payment_method;
ALTER TABLE orders ADD CONSTRAINT ck_orders_payment_method
    CHECK (payment_method IN ('CASH_ON_DELIVERY', 'ONLINE_TEST'));

CREATE TABLE order_payments (
    order_id UUID PRIMARY KEY REFERENCES orders(id) ON DELETE CASCADE,
    amount NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    commission_rate NUMERIC(5, 4) NOT NULL CHECK (commission_rate BETWEEN 0 AND 1),
    commission_amount NUMERIC(12, 2) NOT NULL,
    kitchen_amount NUMERIC(12, 2) NOT NULL,
    paid_at TIMESTAMP WITH TIME ZONE NOT NULL,
    refunded_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_order_payments_commission CHECK (commission_amount = ROUND(amount * commission_rate, 2)),
    CONSTRAINT ck_order_payments_split CHECK (kitchen_amount = amount - commission_amount),
    CONSTRAINT ck_order_payments_refund_time CHECK (refunded_at IS NULL OR refunded_at >= paid_at)
);
