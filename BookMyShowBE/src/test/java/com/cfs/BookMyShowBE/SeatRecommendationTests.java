package com.cfs.BookMyShowBE;

import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.entity.Theatre;
import com.cfs.BookMyShowBE.repository.*;
import com.cfs.BookMyShowBE.service.AiToolsService;
import com.cfs.BookMyShowBE.service.SeatRecommendationService;
import com.razorpay.RazorpayClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
public class SeatRecommendationTests {

    @Autowired
    private SeatRecommendationService recommendationService;

    @Autowired
    private AiToolsService aiToolsService;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private TheatreRepository theatreRepository;

    @Autowired
    private ShowRepository showRepository;

    @Autowired
    private ShowSeatRepository showSeatRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private SeatWaitlistRepository seatWaitlistRepository;

    @MockBean
    private RazorpayClient razorpayClient;

    private List<String> all4x10Seats() {
        List<String> labels = new ArrayList<>();
        for (char row = 'A'; row <= 'D'; row++) {
            for (int col = 1; col <= 10; col++) {
                labels.add(row + String.valueOf(col));
            }
        }
        return labels;
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        seatWaitlistRepository.deleteAll();
        paymentRepository.deleteAll();
        bookingRepository.deleteAll();
        showSeatRepository.deleteAll();
        showRepository.deleteAll();
    }

    @Test
    @DisplayName("Prefers middle-back center adjacent seats over front or corner seats")
    void prefersMiddleBackCenterAdjacentSeats() {
        List<String> all = all4x10Seats();
        // Leave front-row (A1, A2), corner (D1, D2), and sweet-spot (C5, C6) available
        List<String> available = List.of("A1", "A2", "D1", "D2", "C5", "C6");

        var rec = recommendationService.recommendSeats(all, available, 2).orElseThrow();
        assertTrue(rec.adjacent());
        assertEquals(List.of("C5", "C6"), rec.seats());
        assertEquals("Sweet Spot", rec.zoneLabel());
        assertTrue(rec.score() >= 82);
    }

    @Test
    @DisplayName("Falls back to highest-scoring non-adjacent seats when no contiguous block exists")
    void fallsBackWhenNoAdjacentBlockExists() {
        List<String> all = all4x10Seats();
        List<String> available = List.of("A1", "C5", "C7");

        var rec = recommendationService.recommendSeats(all, available, 2).orElseThrow();
        assertFalse(rec.adjacent());
        assertEquals(List.of("C5", "C7"), rec.seats());
    }

    @Test
    @DisplayName("planBestSeatsAndBudget filters by city, budget, and recommends sweet-spot seats")
    void planBestSeatsAndBudgetFiltersAndRecommends() {
        Movie movie = movieRepository.findAll().stream().findFirst().orElseGet(() ->
                movieRepository.save(new Movie("Interstellar", "English", "Sci-Fi", 169, "U/A", "Space epic", null, null)));
        Theatre theatre = theatreRepository.findAll().stream().findFirst().orElseGet(() ->
                theatreRepository.save(new Theatre("INOX Garuda", "Bangalore", "MG Road")));

        LocalDateTime tomorrowEvening = LocalDate.now().plusDays(1).atTime(20, 0);
        Show affordableShow = showRepository.save(new Show(
                movie, theatre, tomorrowEvening, tomorrowEvening.plusHours(3), new BigDecimal("220.00"), 40));
        Show expensiveShow = showRepository.save(new Show(
                movie, theatre, tomorrowEvening.plusHours(1), tomorrowEvening.plusHours(4), new BigDecimal("600.00"), 40));

        for (String label : all4x10Seats()) {
            showSeatRepository.save(new ShowSeat(affordableShow, label));
            showSeatRepository.save(new ShowSeat(expensiveShow, label));
        }

        List<Map<String, Object>> plans = aiToolsService.planBestSeatsAndBudget(
                "Bangalore",
                tomorrowEvening.toLocalDate().toString(),
                2,
                500.0,
                "Interstellar",
                19);

        assertEquals(1, plans.size());
        Map<String, Object> plan = plans.get(0);
        assertEquals("Interstellar", plan.get("movieTitle"));
        assertEquals(0, new BigDecimal("440.00").compareTo((BigDecimal) plan.get("totalCost")));
        assertEquals(Boolean.TRUE, plan.get("adjacent"));
        assertEquals("Sweet Spot", plan.get("viewingZone"));
        @SuppressWarnings("unchecked")
        List<String> seats = (List<String>) plan.get("recommendedSeats");
        assertEquals(2, seats.size());
    }
}
