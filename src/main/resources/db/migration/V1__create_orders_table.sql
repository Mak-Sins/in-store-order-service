CREATE TABLE orders (
    order_id UUID NOT NULL,
    order_type VARCHAR(16) NOT NULL,
    submitted_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    payload_sha256 CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_orders_order_id UNIQUE (order_id)
);
