package com.cfs.BookMyShowBE;

import com.cfs.BookMyShowBE.dto.PaymentOrderResponse;
import com.cfs.BookMyShowBE.dto.WaitlistEntryResponse;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.entity.Theatre;
import com.cfs.BookMyShowBE.entity.WaitlistStatus;
import com.cfs.BookMyShowBE.repository.*;
import com.cfs.BookMyShowBE.security.JwtService;
import com.cfs.BookMyShowBE.service.BookingExpiryWorker;
import com.cfs.BookMyShowBE.service.BookingService;
import com.cfs.BookMyShowBE.service.SeatWaitlistService;
import com.razorpay.Order;
import com.razorpay.OrderClient;
import com.razorpay.PaymentClient;
import com.razorpay.RazorpayClient;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class SeatWaitlistTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingExpiryWorker bookingExpiryWorker;

    @Autowired
    private SeatWaitlistService seatWaitlistService;

    @Autowired
    private CustomerRepository customerRepository;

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

    private Customer alice;
    private Customer bob;
    private Customer charlie;
    private Show testShow;

    @BeforeEach
    void setUp() throws Exception {
        razorpayClient.orders = Mockito.mock(OrderClient.class);
        razorpayClient.payments = Mockito.mock(PaymentClient.class);

        when(razorpayClient.orders.create(any(JSONObject.class))).thenAnswer(invocation -> {
            JSONObject response = new JSONObject();
            response.put("id", "order_mock_" + System.nanoTime());
            return new Order(response);
        });

        cleanUp();

        alice = customerRepository.findByEmail("waitlist-alice@test.com").orElseGet(() ->
                customerRepository.save(new Customer("Alice", "waitlist-alice@test.com", "9888811111", "pass123")));
        bob = customerRepository.findByEmail("waitlist-bob@test.com").orElseGet(() ->
                customerRepository.save(new Customer("Bob", "waitlist-bob@test.com", "9888822222", "pass123")));
        charlie = customerRepository.findByEmail("waitlist-charlie@test.com").orElseGet(() ->
                customerRepository.save(new Customer("Charlie", "waitlist-charlie@test.com", "9888833333", "pass123")));

        Movie movie = movieRepository.findAll().stream().findFirst().orElseGet(() ->
                movieRepository.save(new Movie("Dune: Part Two", "English", "Sci-Fi", 166, "U/A", "Epic sci-fi", null, null)));
        Theatre theatre = theatreRepository.findAll().stream().findFirst().orElseGet(() ->
                theatreRepository.save(new Theatre("PVR Orion", "Bengaluru", "Malleshwaram")));

        testShow = showRepository.save(new Show(
                movie,
                theatre,
                LocalDateTime.now().plusHours(6),
                LocalDateTime.now().plusHours(9),
                new BigDecimal("250.00"),
                2));
        showSeatRepository.save(new ShowSeat(testShow, "A1"));
        showSeatRepository.save(new ShowSeat(testShow, "A2"));
    }

    @AfterEach
    void cleanUp() {
        seatWaitlistRepository.deleteAll();
        paymentRepository.deleteAll();
        bookingRepository.deleteAll();
        showSeatRepository.deleteAll();
        showRepository.deleteAll();
    }

    @Test
    @DisplayName("Rejects waitlist join when enough seats are already available")
    void rejectsWaitlistWhenSeatsAvailable() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> seatWaitlistService.joinWaitlist(testShow.getId(), 2, bob));
        assertTrue(ex.getMessage().contains("already available"));
    }

    @Test
    @DisplayName("Cancelling a booking notifies matching waitlist watchers and leaves larger requests waiting")
    void cancelBookingNotifiesMatchingWatchers() {
        // Alice books both seats -> show is sold out (0 available)
        PaymentOrderResponse order = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1", "A2"), alice);

        // Bob wants 2 seats; Charlie wants 3 seats
        WaitlistEntryResponse bobEntry = seatWaitlistService.joinWaitlist(testShow.getId(), 2, bob);
        WaitlistEntryResponse charlieEntry = seatWaitlistService.joinWaitlist(testShow.getId(), 3, charlie);
        assertEquals(WaitlistStatus.WAITING, bobEntry.status());
        assertEquals(WaitlistStatus.WAITING, charlieEntry.status());

        // Alice cancels -> 2 seats released
        bookingService.cancel(order.bookingId(), alice.getId());

        List<WaitlistEntryResponse> bobWaitlist = seatWaitlistService.getMyWaitlist(bob);
        assertEquals(1, bobWaitlist.size());
        assertEquals(WaitlistStatus.NOTIFIED, bobWaitlist.get(0).status());
        assertNotNull(bobWaitlist.get(0).notifiedAt());

        // Charlie wanted 3 seats, only 2 are free -> still WAITING
        List<WaitlistEntryResponse> charlieWaitlist = seatWaitlistService.getMyWaitlist(charlie);
        assertEquals(1, charlieWaitlist.size());
        assertEquals(WaitlistStatus.WAITING, charlieWaitlist.get(0).status());
    }

    @Test
    @DisplayName("Expiring a pending booking notifies waitlist watchers")
    void expiryWorkerNotifiesWatchers() {
        PaymentOrderResponse order = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1", "A2"), alice);

        seatWaitlistService.joinWaitlist(testShow.getId(), 1, bob);

        boolean expired = bookingExpiryWorker.expireSingleBooking(
                order.bookingId(), LocalDateTime.now().plusMinutes(1));
        assertTrue(expired);

        List<WaitlistEntryResponse> bobWaitlist = seatWaitlistService.getMyWaitlist(bob);
        assertEquals(1, bobWaitlist.size());
        assertEquals(WaitlistStatus.NOTIFIED, bobWaitlist.get(0).status());
    }

    @Test
    @DisplayName("Waitlist REST endpoints enforce auth, support join/acknowledge/delete, and isolate users")
    void waitlistControllerEndpointsAndIsolation() throws Exception {
        bookingService.createBookingWithPayment(testShow.getId(), List.of("A1", "A2"), alice);

        String bobToken = jwtService.generateToken(bob);
        String charlieToken = jwtService.generateToken(charlie);

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/waitlist/me"))
                .andExpect(status().isUnauthorized());

        // Bob joins waitlist via HTTP
        String body = mockMvc.perform(post("/api/v1/waitlist/shows/" + testShow.getId())
                        .param("desiredSeats", "2")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.desiredSeats").value(2))
                .andReturn().getResponse().getContentAsString();

        Long waitlistId = new JSONObject(body).getLong("id");

        // Charlie cannot acknowledge or delete Bob's waitlist entry -> 404
        mockMvc.perform(post("/api/v1/waitlist/" + waitlistId + "/acknowledge")
                        .header("Authorization", "Bearer " + charlieToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/waitlist/" + waitlistId)
                        .header("Authorization", "Bearer " + charlieToken))
                .andExpect(status().isNotFound());

        // Bob can delete his own entry -> 204
        mockMvc.perform(delete("/api/v1/waitlist/" + waitlistId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/waitlist/me")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
