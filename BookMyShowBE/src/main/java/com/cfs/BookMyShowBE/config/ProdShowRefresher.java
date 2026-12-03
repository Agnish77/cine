package com.cfs.BookMyShowBE.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ensures rolling upcoming showtimes exist in production so the demo catalog
 * never expires after the initial Flyway seed window passes.
 */
@Component
@Profile("prod")
public class ProdShowRefresher implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProdShowRefresher.class);

    private static final String ENSURE_UPCOMING_SHOWS_SQL = """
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
                CROSS JOIN generate_series(0, 3) AS d(day_offset)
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
            CROSS JOIN generate_series(1, 10) AS n(seat_num)
            """;

    private final JdbcTemplate jdbcTemplate;

    public ProdShowRefresher(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        refreshUpcomingShows();
    }

    @Scheduled(cron = "0 0 2 * * *")
    @Transactional
    public void refreshUpcomingShows() {
        try {
            int insertedSeats = jdbcTemplate.update(ENSURE_UPCOMING_SHOWS_SQL);
            if (insertedSeats > 0) {
                log.info("ProdShowRefresher seeded {} new show_seats for upcoming rolling dates.", insertedSeats);
            }
        } catch (Exception ex) {
            log.warn("ProdShowRefresher skipped due to error: {}", ex.getMessage());
        }
    }
}
