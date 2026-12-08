INSERT INTO theatres (name, city, address) VALUES
    ('PVR Orion Mall', 'Bangalore', 'Dr Rajkumar Road, Rajajinagar'),
    ('INOX Garuda Mall', 'Bangalore', 'Magrath Road, Ashok Nagar'),
    ('PVR ICON Phoenix', 'Mumbai', 'High Street Phoenix, Lower Parel'),
    ('INOX Megaplex Malad', 'Mumbai', 'Inorbit Mall, Malad West'),
    ('PVR Directors Cut', 'Delhi', 'Ambience Mall, Vasant Kunj'),
    ('INOX Nehru Place', 'Delhi', 'Nehru Place District Centre');

INSERT INTO movies (title, language, genre, duration_minutes, certificate, description, poster_url, trailer_url, active) VALUES
    ('Inception', 'English', 'Sci-Fi', 148, 'U/A', 'A thief who steals corporate secrets through dream-sharing technology.', 'https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500&auto=format&fit=crop&q=60', NULL, TRUE),
    ('Interstellar', 'English', 'Sci-Fi', 169, 'U/A', 'A team of explorers travel through a wormhole in space in an attempt to ensure humanity''s survival.', 'https://images.unsplash.com/photo-1451187580459-43490279c0fa?w=500&auto=format&fit=crop&q=60', NULL, TRUE),
    ('The Dark Knight', 'English', 'Action', 152, 'U/A', 'When the Joker wreaks havoc on Gotham, Batman faces his greatest psychological test.', 'https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=500&auto=format&fit=crop&q=60', NULL, TRUE),
    ('Avatar: The Way of Water', 'English', 'Sci-Fi', 192, 'U/A', 'Jake Sully lives with his newfound family on the extrasolar moon Pandora.', 'https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=500&auto=format&fit=crop&q=60', NULL, TRUE),
    ('Dune: Part Two', 'English', 'Sci-Fi', 166, 'U/A', 'Paul Atreides unites with Chani and the Fremen while seeking revenge against the conspirators.', 'https://images.unsplash.com/photo-1534447677768-be436bb09401?w=500&auto=format&fit=crop&q=60', NULL, TRUE),
    ('3 Idiots', 'Hindi', 'Drama', 170, 'U/A', 'Two friends embark on a quest for a lost buddy while recalling their college days.', 'https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=500&auto=format&fit=crop&q=60', NULL, TRUE);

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
CROSS JOIN (VALUES (0), (1), (2)) AS d(day_offset)
CROSS JOIN (VALUES
    (TIME '14:30:00', 250.00::NUMERIC(38,2)),
    (TIME '19:00:00', 320.00::NUMERIC(38,2))
) AS t(slot_time, price)
WHERE (m.id + th.id + d.day_offset) % 2 = 0;

INSERT INTO show_seats (show_id, seat_label, reserved)
SELECT
    s.id,
    r.row_letter || n.seat_num::TEXT,
    FALSE
FROM shows s
CROSS JOIN (VALUES ('A'), ('B'), ('C'), ('D'), ('E')) AS r(row_letter)
CROSS JOIN generate_series(1, 10) AS n(seat_num);
