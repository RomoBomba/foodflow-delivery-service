CREATE TABLE payment_cards (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    last_four VARCHAR(4) NOT NULL CHECK (last_four ~ '^[0-9]{4}$'),
    expiry VARCHAR(5) NOT NULL CHECK (expiry ~ '^(0[1-9]|1[0-2])/[0-9]{2}$'),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_payment_cards_mask UNIQUE (customer_id, last_four, expiry)
);

ALTER TABLE order_payments ADD COLUMN card_last_four VARCHAR(4)
    CHECK (card_last_four IS NULL OR card_last_four ~ '^[0-9]{4}$');
