package com.cfs.BookMyShowBE.config;

import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.entity.Theatre;
import com.cfs.BookMyShowBE.repository.BookingRepository;
import com.cfs.BookMyShowBE.repository.CustomerRepository;
import com.cfs.BookMyShowBE.repository.MovieRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import com.cfs.BookMyShowBE.repository.TheatreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Component
@Profile("dev")
public class DevDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataInitializer.class);

    private final TheatreRepository theatreRepository;
    private final MovieRepository movieRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final CustomerRepository customerRepository;
    private final BookingRepository bookingRepository;
    private final PasswordEncoder passwordEncoder;

    public DevDataInitializer(TheatreRepository theatreRepository,
                              MovieRepository movieRepository,
                              ShowRepository showRepository,
                              ShowSeatRepository showSeatRepository,
                              CustomerRepository customerRepository,
                              BookingRepository bookingRepository,
                              PasswordEncoder passwordEncoder) {
        this.theatreRepository = theatreRepository;
        this.movieRepository = movieRepository;
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.customerRepository = customerRepository;
        this.bookingRepository = bookingRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        // Seed default dev-only user accounts if they don't exist
        String devPassword = "DevDemo@2026!";
        if (!customerRepository.existsByEmail("demo@example.com")) {
            Customer demoUser = new Customer(
                    "CinePass Demo",
                    "demo@example.com",
                    "9876543210",
                    passwordEncoder.encode(devPassword),
                    "ROLE_CUSTOMER"
            );
            customerRepository.save(demoUser);
            log.info("Seeded dev user demo@example.com");
        }

        if (!customerRepository.existsByEmail("alex@example.com")) {
            Customer alexUser = new Customer(
                    "Alex Morgan",
                    "alex@example.com",
                    "9876543211",
                    passwordEncoder.encode(devPassword),
                    "ROLE_CUSTOMER"
            );
            customerRepository.save(alexUser);
            log.info("Seeded dev user alex@example.com");
        }

        if (theatreRepository.count() > 0 && movieRepository.count() > 1) {
            log.info("Dev data already initialized, skipping.");
            return;
        }

        log.info("Initializing rich development dataset for all 5 cities...");

        // 1. Theatres in 5 cities
        List<Theatre> theatres = List.of(
                new Theatre("PVR Forum Koramangala", "Bengaluru", "Hosur Road, Koramangala"),
                new Theatre("PVR Director's Cut", "Delhi", "Ambience Mall, Vasant Kunj"),
                new Theatre("INOX Megaplex", "Mumbai", "Inorbit Mall, Malad West"),
                new Theatre("Prasads Multiplex", "Hyderabad", "NTR Gardens, Khairatabad"),
                new Theatre("Cinepolis Westend", "Pune", "Westend Mall, Aundh")
        );
        theatres = theatreRepository.saveAll(theatres);

        // 2. Movies
        List<Movie> movies = new ArrayList<>();
        Movie inception = movieRepository.findByTitle("Inception").orElseGet(() ->
                new Movie("Inception", "English", "Sci-Fi", 148, "U/A",
                        "A thief who steals corporate secrets through dream-sharing technology.",
                        "https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500&auto=format&fit=crop&q=60", null));
        inception.setActive(true);
        if (inception.getPosterUrl() == null || inception.getPosterUrl().isBlank()) {
            inception.setPosterUrl("https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500&auto=format&fit=crop&q=60");
        }
        movies.add(inception);

        Movie interstellar = movieRepository.findByTitle("Interstellar").orElseGet(() ->
                new Movie("Interstellar", "English", "Sci-Fi", 169, "U/A",
                        "A team of explorers travel through a wormhole in space in an attempt to ensure humanity's survival.",
                        "https://images.unsplash.com/photo-1451187580459-43490279c0fa?w=500&auto=format&fit=crop&q=60", null));
        interstellar.setActive(true);
        movies.add(interstellar);

        Movie darkKnight = movieRepository.findByTitle("The Dark Knight").orElseGet(() ->
                new Movie("The Dark Knight", "English", "Action", 152, "U/A",
                        "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological and physical tests.",
                        "https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=500&auto=format&fit=crop&q=60", null));
        darkKnight.setActive(true);
        movies.add(darkKnight);

        Movie avatar = movieRepository.findByTitle("Avatar: The Way of Water").orElseGet(() ->
                new Movie("Avatar: The Way of Water", "English", "Sci-Fi", 192, "U/A",
                        "Jake Sully lives with his newfound family formed on the extrasolar moon Pandora.",
                        "https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=500&auto=format&fit=crop&q=60", null));
        avatar.setActive(true);
        movies.add(avatar);

        movies = movieRepository.saveAll(movies);

        // 3. Create Shows across dates and cities
        LocalDate today = LocalDate.now();
        List<LocalDate> showDates = List.of(today, today.plusDays(1), today.plusDays(2));
        List<LocalTime> showTimes = List.of(LocalTime.of(15, 0), LocalTime.of(19, 0), LocalTime.of(21, 30));

        for (Theatre theatre : theatres) {
            for (Movie movie : movies) {
                for (int d = 0; d < showDates.size(); d++) {
                    LocalDate date = showDates.get(d);
                    LocalTime time = showTimes.get((theatre.getName().length() + movie.getTitle().length() + d) % showTimes.size());
                    LocalDateTime startsAt = LocalDateTime.of(date, time);
                    LocalDateTime endsAt = startsAt.plusMinutes(movie.getDurationMinutes() != null ? movie.getDurationMinutes() : 150);

                    if (!showRepository.existsByMovieIdAndTheatreIdAndStartsAt(movie.getId(), theatre.getId(), startsAt)) {
                        BigDecimal price = BigDecimal.valueOf(250 + (d * 50));
                        Show show = new Show(movie, theatre, startsAt, endsAt, price, 10);
                        show = showRepository.save(show);

                        List<ShowSeat> seats = new ArrayList<>();
                        for (int s = 1; s <= 10; s++) {
                            seats.add(new ShowSeat(show, "A" + s));
                        }
                        showSeatRepository.saveAll(seats);
                    }
                }
            }
        }

        log.info("Successfully seeded development data for {} theatres, {} movies, and scheduled shows.",
                theatres.size(), movies.size());

        // 4. Seed dev booking for demo@example.com if none exists
        if (bookingRepository.count() == 0) {
            Customer demoCustomer = customerRepository.findByEmail("demo@example.com").orElse(null);
            Show firstShow = showRepository.findAll().stream().findFirst().orElse(null);
            if (demoCustomer != null && firstShow != null) {
                Booking demoBooking = new Booking(
                        firstShow,
                        demoCustomer,
                        BigDecimal.valueOf(500),
                        List.of("A1", "A2"),
                        BookingStatus.CONFIRMED
                );
                bookingRepository.save(demoBooking);

                List<ShowSeat> showSeats = showSeatRepository.findByShowIdOrderByIdAsc(firstShow.getId());
                for (ShowSeat seat : showSeats) {
                    if ("A1".equals(seat.getSeatLabel()) || "A2".equals(seat.getSeatLabel())) {
                        seat.setReserved(true);
                    }
                }
                showSeatRepository.saveAll(showSeats);
                log.info("Seeded confirmed dev booking for demo@example.com on show {}", firstShow.getId());
            }
        }
    }
}
