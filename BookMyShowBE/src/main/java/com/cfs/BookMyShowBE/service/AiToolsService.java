package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.dto.MovieResponse;
import com.cfs.BookMyShowBE.dto.ShowResponse;
import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.repository.BookingRepository;
import com.cfs.BookMyShowBE.repository.MovieRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AiToolsService {

    private final MovieRepository movieRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final BookingRepository bookingRepository;
    private final SeatRecommendationService seatRecommendationService;

    public AiToolsService(MovieRepository movieRepository,
                          ShowRepository showRepository,
                          ShowSeatRepository showSeatRepository,
                          BookingRepository bookingRepository,
                          SeatRecommendationService seatRecommendationService) {
        this.movieRepository = movieRepository;
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.bookingRepository = bookingRepository;
        this.seatRecommendationService = seatRecommendationService;
    }

    @Tool(description = "Find active movies filtered optionally by genre, language, and/or city")
    @Transactional(readOnly = true)
    public List<MovieResponse> findMovies(
            @ToolParam(required = false, description = "Optional movie genre such as Sci-Fi, Action, Drama, Comedy") String genre,
            @ToolParam(required = false, description = "Optional movie language such as English, Hindi, Tamil") String language,
            @ToolParam(required = false, description = "Optional city name where shows are playing, e.g. Bangalore, Mumbai") String city) {

        String trimmedCity = (city != null && !city.isBlank()) ? city.trim() : null;
        if ("bengaluru".equalsIgnoreCase(trimmedCity)) {
            trimmedCity = "Bangalore";
        }
        List<Movie> candidates = trimmedCity != null
                ? showRepository.findActiveMoviesByCity(trimmedCity)
                : movieRepository.findByActiveTrueOrderByTitle();

        return candidates.stream()
                .filter(m -> {
                    boolean matchesGenre = genre == null || genre.isBlank() ||
                            (m.getGenre() != null && m.getGenre().toLowerCase().contains(genre.trim().toLowerCase()));
                    boolean matchesLanguage = language == null || language.isBlank() ||
                            (m.getLanguage() != null && m.getLanguage().equalsIgnoreCase(language.trim()));
                    return matchesGenre && matchesLanguage;
                })
                .map(MovieResponse::from)
                .toList();
    }

    @Tool(description = "Get active movie shows for a given city and date")
    @Transactional(readOnly = true)
    public List<ShowResponse> getShowsByCityAndDate(
            @ToolParam(required = true, description = "City name such as Bangalore, Mumbai, or Delhi") String city,
            @ToolParam(required = false, description = "Date in YYYY-MM-DD format; defaults to today if omitted") String date) {

        String queryCity = (city != null && !city.isBlank()) ? city.trim() : "Bangalore";
        if ("bengaluru".equalsIgnoreCase(queryCity)) {
            queryCity = "Bangalore";
        }
        LocalDate queryDate;
        if (date == null || date.isBlank()) {
            queryDate = LocalDate.now();
        } else {
            try {
                queryDate = LocalDate.parse(date.trim());
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("Invalid date format '" + date + "'. Expected YYYY-MM-DD.");
            }
        }

        LocalDateTime from = queryDate.atStartOfDay();
        LocalDateTime to = from.plusDays(1);

        LocalDateTime now = LocalDateTime.now();
        List<Show> shows = showRepository.findActiveShows(queryCity, from, to).stream()
                .filter(show -> show.getStartsAt() == null || show.getStartsAt().isAfter(now))
                .toList();
        if (shows.isEmpty()) {
            return List.of();
        }

        List<Long> showIds = shows.stream().map(Show::getId).toList();
        Map<Long, List<String>> seatsByShowId = showSeatRepository.findAvailableSeatsGroupedByShowId(showIds);

        return shows.stream()
                .map(show -> ShowResponse.from(show, seatsByShowId.getOrDefault(show.getId(), List.of())))
                .toList();
    }

    @Tool(description = "Check seat availability, show timing, and ticket price for a specific show ID")
    @Transactional(readOnly = true)
    public Map<String, Object> checkSeatAvailability(
            @ToolParam(required = true, description = "Numeric ID of the show") Long showId) {

        if (showId == null) {
            return Map.of("error", "showId is required");
        }

        Show show = showRepository.findShowWithDetails(showId).orElse(null);
        if (show == null) {
            return Map.of("error", "Show not found with ID: " + showId);
        }

        List<String> availableSeats = showSeatRepository.findAvailableSeats(showId);
        List<String> allSeatLabels = showSeatRepository.findByShowIdOrderByIdAsc(showId).stream()
                .map(ShowSeat::getSeatLabel)
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("showId", show.getId());
        details.put("movieTitle", show.getMovie() != null ? show.getMovie().getTitle() : "Unknown");
        details.put("theatreName", show.getTheatre() != null ? show.getTheatre().getName() : "Unknown");
        details.put("theatreCity", show.getTheatre() != null ? show.getTheatre().getCity() : "Unknown");
        details.put("startsAt", show.getStartsAt());
        details.put("ticketPrice", show.getTicketPrice());
        details.put("availableSeatCount", show.getAvailableSeats());
        details.put("availableSeats", availableSeats);
        seatRecommendationService.recommendSeats(allSeatLabels, availableSeats, Math.min(2, Math.max(1, availableSeats.size())))
                .ifPresent(rec -> details.put("recommendedSweetSpotSeats", rec));
        return details;
    }

    @Tool(description = "Find the best shows and adjacent sweet-spot seats within a budget for a city, date, seat count, and optional movie title or after-hour filter")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> planBestSeatsAndBudget(
            @ToolParam(required = true, description = "City name such as Bangalore, Mumbai, or Delhi") String city,
            @ToolParam(required = false, description = "Date in YYYY-MM-DD format; defaults to today if omitted") String date,
            @ToolParam(required = false, description = "Number of seats needed (1 to 10); defaults to 2") Integer seatCount,
            @ToolParam(required = false, description = "Optional maximum total budget in INR for all seats combined") Double maxTotalBudget,
            @ToolParam(required = false, description = "Optional movie title substring to filter by") String movieTitle,
            @ToolParam(required = false, description = "Optional earliest show start hour (0-23), e.g. 19 for shows at or after 7 PM") Integer afterHour) {

        String queryCity = (city != null && !city.isBlank()) ? city.trim() : "Bangalore";
        if ("bengaluru".equalsIgnoreCase(queryCity)) {
            queryCity = "Bangalore";
        }
        int requestedSeats = seatCount != null ? Math.max(1, Math.min(10, seatCount)) : 2;

        LocalDate queryDate;
        if (date == null || date.isBlank()) {
            queryDate = LocalDate.now();
        } else {
            try {
                queryDate = LocalDate.parse(date.trim());
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("Invalid date format '" + date + "'. Expected YYYY-MM-DD.");
            }
        }

        LocalDateTime from = queryDate.atStartOfDay();
        LocalDateTime to = from.plusDays(1);
        LocalDateTime now = LocalDateTime.now();

        List<Show> shows = showRepository.findActiveShows(queryCity, from, to).stream()
                .filter(show -> show.getStartsAt() == null || show.getStartsAt().isAfter(now))
                .filter(show -> show.getAvailableSeats() >= requestedSeats)
                .filter(show -> movieTitle == null || movieTitle.isBlank()
                        || (show.getMovie() != null && show.getMovie().getTitle() != null
                        && show.getMovie().getTitle().toLowerCase().contains(movieTitle.trim().toLowerCase())))
                .filter(show -> afterHour == null
                        || (show.getStartsAt() != null && show.getStartsAt().getHour() >= afterHour))
                .filter(show -> {
                    if (maxTotalBudget == null || show.getTicketPrice() == null) return true;
                    BigDecimal total = show.getTicketPrice().multiply(BigDecimal.valueOf(requestedSeats));
                    return total.doubleValue() <= maxTotalBudget;
                })
                .toList();

        if (shows.isEmpty()) {
            return List.of();
        }

        List<Long> showIds = shows.stream().map(Show::getId).toList();
        Map<Long, List<String>> availableByShow = showSeatRepository.findAvailableSeatsGroupedByShowId(showIds);

        record RankedPlan(int score, BigDecimal totalCost, Map<String, Object> payload) {}
        List<RankedPlan> ranked = new ArrayList<>();

        for (Show show : shows) {
            List<String> avail = availableByShow.getOrDefault(show.getId(), List.of());
            if (avail.size() < requestedSeats) continue;

            List<String> allLabels = showSeatRepository.findByShowIdOrderByIdAsc(show.getId()).stream()
                    .map(ShowSeat::getSeatLabel)
                    .toList();
            var recOpt = seatRecommendationService.recommendSeats(allLabels, avail, requestedSeats);
            if (recOpt.isEmpty()) continue;

            var rec = recOpt.get();
            BigDecimal totalCost = show.getTicketPrice() != null
                    ? show.getTicketPrice().multiply(BigDecimal.valueOf(requestedSeats))
                    : BigDecimal.ZERO;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("movieTitle", show.getMovie() != null ? show.getMovie().getTitle() : "Unknown");
            item.put("theatreName", show.getTheatre() != null ? show.getTheatre().getName() : "Unknown");
            item.put("city", show.getTheatre() != null ? show.getTheatre().getCity() : queryCity);
            item.put("startsAt", show.getStartsAt());
            item.put("ticketPrice", show.getTicketPrice());
            item.put("totalCost", totalCost);
            item.put("recommendedSeats", rec.seats());
            item.put("adjacent", rec.adjacent());
            item.put("viewingZone", rec.zoneLabel());
            item.put("viewingScore", rec.score());
            ranked.add(new RankedPlan(rec.score(), totalCost, item));
        }

        return ranked.stream()
                .sorted(Comparator.comparingInt(RankedPlan::score).reversed()
                        .thenComparing(RankedPlan::totalCost))
                .limit(5)
                .map(RankedPlan::payload)
                .toList();
    }

    /**
     * Returns ONLY the authenticated customer's own recent bookings without
     * exposing internal DB IDs.
     * Never accepts any user identifier from the LLM.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMyBookingsForUser(Customer currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            return List.of();
        }
        return bookingRepository.findByCustomerIdOrderByBookedAtDesc(currentUser.getId(), PageRequest.of(0, 10))
                .getContent()
                .stream()
                .map(this::toSanitizedBookingSummary)
                .toList();
    }

    private Map<String, Object> toSanitizedBookingSummary(Booking booking) {
        Show show = booking.getShow();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("movieTitle", show != null && show.getMovie() != null ? show.getMovie().getTitle() : "Unknown");
        summary.put("theatreName", show != null && show.getTheatre() != null ? show.getTheatre().getName() : "Unknown");
        summary.put("theatreCity", show != null && show.getTheatre() != null ? show.getTheatre().getCity() : "Unknown");
        summary.put("showStartsAt", show != null ? show.getStartsAt() : null);
        summary.put("seatLabels", booking.getSeatLabels() != null ? List.copyOf(booking.getSeatLabels()) : List.of());
        summary.put("totalAmount", booking.getTotalAmount());
        summary.put("status", booking.getStatus() != null ? booking.getStatus().name() : null);
        summary.put("bookedAt", booking.getBookedAt());
        summary.put("expiresAt", booking.getBookedAt() != null ? booking.getBookedAt().plusMinutes(10) : null);
        return summary;
    }
}
