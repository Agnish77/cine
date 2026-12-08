CREATE TABLE seat_waitlist (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL REFERENCES shows (id),
    customer_id BIGINT NOT NULL REFERENCES customers (id),
    desired_seats INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(32) NOT NULL DEFAULT 'WAITING',
    created_at TIMESTAMP(6) NOT NULL,
    notified_at TIMESTAMP(6),
    CONSTRAINT uk_waitlist_show_customer UNIQUE (show_id, customer_id)
);

CREATE INDEX idx_waitlist_show_status ON seat_waitlist (show_id, status);
CREATE INDEX idx_waitlist_customer_status ON seat_waitlist (customer_id, status);
