CREATE TABLE notification_preferences (
    user_id UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    email_enabled BOOLEAN NOT NULL,
    sms_enabled BOOLEAN NOT NULL,
    push_enabled BOOLEAN NOT NULL
);

CREATE TABLE order_notifications (
    id UUID PRIMARY KEY,
    history_id UUID NOT NULL REFERENCES order_status_history (id) ON DELETE CASCADE,
    recipient_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind VARCHAR(24) NOT NULL CHECK (kind IN (
        'NEW_ORDER', 'ACCEPTED', 'DELIVERING', 'COMPLETED', 'CUSTOMER_CANCELLED', 'KITCHEN_CANCELLED'
    )),
    refunded_amount NUMERIC(14, 2) CHECK (refunded_amount >= 0),
    email_simulated BOOLEAN NOT NULL,
    sms_simulated BOOLEAN NOT NULL,
    push_simulated BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    read_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uk_order_notification_recipient UNIQUE (history_id, recipient_id)
);

CREATE INDEX idx_order_notification_feed ON order_notifications (recipient_id, created_at DESC, id DESC);
CREATE INDEX idx_order_notification_unread ON order_notifications (recipient_id) WHERE read_at IS NULL;
