CREATE TABLE delivery_outbox (
    event_id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ,
    CONSTRAINT uq_delivery_outbox_order_id UNIQUE (order_id),
    CONSTRAINT fk_delivery_outbox_order FOREIGN KEY (order_id)
        REFERENCES orders(order_id)
);

CREATE INDEX idx_delivery_outbox_pending
    ON delivery_outbox(created_at)
    WHERE status = 'PENDING';
