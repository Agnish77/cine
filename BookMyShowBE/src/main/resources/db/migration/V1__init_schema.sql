CREATE TABLE movies (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(255),
    language VARCHAR(255),
    genre VARCHAR(255),
    duration_minutes INTEGER,
    certificate VARCHAR(255),
    description VARCHAR(255),
    poster_url VARCHAR(255),
    trailer_url VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_movie_title UNIQUE (title)
);

CREATE TABLE theatres (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255),
    city VARCHAR(255),
    address VARCHAR(255)
);

CREATE TABLE customers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255),
    email VARCHAR(200) NOT NULL,
    phone VARCHAR(200) NOT NULL,
    password VARCHAR(255),
    role VARCHAR(255),
    CONSTRAINT uk_customer_phone UNIQUE (phone),
    CONSTRAINT uk_customer_email UNIQUE (email)
);

CREATE TABLE shows (
    id BIGSERIAL PRIMARY KEY,
    starts_at TIMESTAMP(6),
    ends_at TIMESTAMP(6),
    movie_id BIGINT NOT NULL REFERENCES movies (id),
    theatre_id BIGINT NOT NULL REFERENCES theatres (id),
    total_seats INTEGER NOT NULL,
    available_seats INTEGER NOT NULL,
    ticket_price NUMERIC(38, 2),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE show_seats (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL REFERENCES shows (id),
    seat_label VARCHAR(255) NOT NULL,
    reserved BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_show_seat UNIQUE (show_id, seat_label)
);

CREATE TABLE bookings (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL REFERENCES shows (id),
    customer_id BIGINT REFERENCES customers (id),
    customer_name VARCHAR(255),
    customer_email VARCHAR(255),
    customer_phone VARCHAR(255),
    total_amount NUMERIC(38, 2),
    booked_at TIMESTAMP(6),
    status VARCHAR(255)
);

CREATE TABLE booking_seats (
    booking_id BIGINT NOT NULL REFERENCES bookings (id),
    seat_label VARCHAR(255) NOT NULL
);

CREATE TABLE payments (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL UNIQUE REFERENCES bookings (id),
    razorpay_order_id VARCHAR(255) NOT NULL,
    razorpay_payment_id VARCHAR(255),
    razorpay_signature VARCHAR(255),
    amount NUMERIC(38, 2) NOT NULL,
    currency VARCHAR(255) NOT NULL,
    status VARCHAR(255) NOT NULL,
    created_at TIMESTAMP(6),
    updated_at TIMESTAMP(6),
    CONSTRAINT uk_razorpay_order_id UNIQUE (razorpay_order_id)
);

CREATE INDEX idx_bookings_status_booked_at ON bookings (status, booked_at);
CREATE INDEX idx_bookings_customer_booked_at ON bookings (customer_id, booked_at);
CREATE INDEX idx_shows_theatre_starts_at ON shows (theatre_id, starts_at);
CREATE INDEX idx_show_seats_show_reserved ON show_seats (show_id, reserved);
