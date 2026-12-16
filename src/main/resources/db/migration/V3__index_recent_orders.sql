CREATE INDEX idx_orders_recent
    ON orders (submitted_at DESC, order_id ASC);
