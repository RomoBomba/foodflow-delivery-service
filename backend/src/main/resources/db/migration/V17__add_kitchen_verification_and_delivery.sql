ALTER TABLE kitchens
    ADD COLUMN pickup_address VARCHAR(240),
    ADD COLUMN verified_by UUID REFERENCES users (id),
    ADD COLUMN verified_at TIMESTAMP WITH TIME ZONE,
    ADD CONSTRAINT ck_kitchen_verification CHECK (
        (verified_by IS NULL) = (verified_at IS NULL)
        AND (verified_at IS NULL OR (pickup_address IS NOT NULL AND btrim(pickup_address) <> ''))
    );

ALTER TABLE orders
    ADD COLUMN delivery_route VARCHAR(32),
    ADD COLUMN delivery_started_at TIMESTAMP WITH TIME ZONE,
    ADD CONSTRAINT ck_order_delivery CHECK (
        (delivery_route IS NULL) = (delivery_started_at IS NULL)
        AND (delivery_started_at IS NULL OR status IN ('DELIVERING', 'COMPLETED'))
    );
