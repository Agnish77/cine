-- Expand CinePass to Hyderabad, Pune, Kolkata, and Chennai and ensure every movie has daily showtimes in every city

INSERT INTO theatres (name, city, address)
SELECT v.name, v.city, v.address
FROM (VALUES
    ('AMB Cinemas Gachibowli', 'Hyderabad', 'Kondapur Main Road, Gachibowli'),
    ('PVR Next Galleria', 'Hyderabad', 'Panjagutta Metro Mall'),
    ('PVR ICON Pavillion', 'Pune', 'Senapati Bapat Road, Shivajinagar'),
    ('INOX Bund Garden', 'Pune', 'Bund Garden Road, Camp'),
    ('INOX South City', 'Kolkata', 'Prince Anwar Shah Road, Jadavpur'),
    ('PVR Mani Square', 'Kolkata', 'EM Bypass, Maniktala'),
    ('PVR Sathyam Cinemas', 'Chennai', 'Royapettah High Road'),
    ('INOX Marina Mall', 'Chennai', 'OMR Egattur, Navalur')
) AS v(name, city, address)
WHERE NOT EXISTS (
    SELECT 1 FROM theatres t WHERE LOWER(t.name) = LOWER(v.name) AND LOWER(t.city) = LOWER(v.city)
);

-- Schedule 3 daily showtimes for the next 5 days so every movie is available in every city every day
WITH new_shows AS (
    INSERT INTO shows (starts_at, ends_at, movie_id, theatre_id, total_seats, available_seats, ticket_price, active, version)
    SELECT
        (CURRENT_DATE + d.day_offset) + t.slot_time,
        (CURRENT_DATE + d.day_offset) + t.slot_time + (m.duration_minutes * INTERVAL '1 minute'),
        m.id,
        th.id,
        50,
        50,
        t.price,
        TRUE,
        0
    FROM movies m
    CROSS JOIN theatres th
    CROSS JOIN generate_series(0, 4) AS d(day_offset)
    CROSS JOIN (VALUES
        (TIME '11:00:00', 220.00::NUMERIC(38,2)),
        (TIME '14:30:00', 260.00::NUMERIC(38,2)),
        (TIME '19:15:00', 340.00::NUMERIC(38,2))
    ) AS t(slot_time, price)
    WHERE m.active = TRUE
      AND (m.id + th.id) % 2 = 0
      AND NOT EXISTS (
          SELECT 1 FROM shows s
          WHERE s.movie_id = m.id
            AND s.theatre_id = th.id
            AND s.starts_at = ((CURRENT_DATE + d.day_offset) + t.slot_time)
      )
    RETURNING id
)
INSERT INTO show_seats (show_id, seat_label, reserved)
SELECT
    ns.id,
    r.row_letter || n.seat_num::TEXT,
    FALSE
FROM new_shows ns
CROSS JOIN (VALUES ('A'), ('B'), ('C'), ('D'), ('E')) AS r(row_letter)
CROSS JOIN generate_series(1, 10) AS n(seat_num);
