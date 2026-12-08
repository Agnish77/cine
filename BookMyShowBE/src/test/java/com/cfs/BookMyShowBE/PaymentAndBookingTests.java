package com.cfs.BookMyShowBE;

import com.cfs.BookMyShowBE.dto.BookingResponse;
import com.cfs.BookMyShowBE.dto.PaymentOrderResponse;
import com.cfs.BookMyShowBE.dto.PaymentVerificationRequest;
import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Payment;
import com.cfs.BookMyShowBE.entity.PaymentStatus;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.entity.Theatre;
import com.cfs.BookMyShowBE.repository.*;
import com.cfs.BookMyShowBE.security.JwtService;
import com.cfs.BookMyShowBE.service.BookingExpiryWorker;
import com.cfs.BookMyShowBE.service.BookingService;
import com.cfs.BookMyShowBE.service.CatalogService;
import com.cfs.BookMyShowBE.service.ResourceNotFoundException;
import com.cfs.BookMyShowBE.service.SeatUnavailableException;
import com.razorpay.Order;
import com.razorpay.OrderClient;
import com.razorpay.PaymentClient;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Refund;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class PaymentAndBookingTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingExpiryWorker bookingExpiryWorker;

    @Autowired
    private CatalogService catalogService;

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

    @MockBean
    private RazorpayClient razorpayClient;

    @Value("${razorpay.key.secret}")
    private String keySecret;

    @Value("${razorpay.webhook.secret}")
    private String webhookSecret;

    private Customer testCustomer1;
    private Customer testCustomer2;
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

        when(razorpayClient.payments.refund(any(String.class), any(JSONObject.class))).thenAnswer(invocation -> {
            JSONObject response = new JSONObject();
            response.put("id", "rfnd_mock_" + System.nanoTime());
            return new Refund(response);
        });

        when(razorpayClient.payments.fetch(any(String.class))).thenAnswer(invocation -> {
            JSONObject response = new JSONObject();
            response.put("id", invocation.getArgument(0, String.class));
            response.put("amount", 25000L); // 250.00 INR in paise
            response.put("currency", "INR");
            return new com.razorpay.Payment(response);
        });

        paymentRepository.deleteAll();
        bookingRepository.deleteAll();
        showSeatRepository.deleteAll();
        showRepository.deleteAll();

        testCustomer1 = customerRepository.findByEmail("alice@test.com").orElseGet(() ->
                customerRepository.save(new Customer("Alice", "alice@test.com", "9999911111", "pass123")));

        testCustomer2 = customerRepository.findByEmail("bob@test.com").orElseGet(() ->
                customerRepository.save(new Customer("Bob", "bob@test.com", "9999922222", "pass456")));

        Movie movie = movieRepository.findAll().stream().findFirst().orElseGet(() ->
                movieRepository.save(new Movie("Inception", "English", "Sci-Fi", 148, "UA", "Dream movie", "p.jpg", "t.mp4")));

        Theatre theatre = theatreRepository.findAll().stream().findFirst().orElseGet(() ->
                theatreRepository.save(new Theatre("PVR Forum", "Bangalore", "Koramangala")));

        testShow = showRepository.save(new Show(movie, theatre,
                LocalDateTime.now().plusDays(1),
                LocalDateTime.now().plusDays(1).plusHours(2),
                new BigDecimal("250.00"), 10));

        List<ShowSeat> seats = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            seats.add(new ShowSeat(testShow, "A" + i));
        }
        showSeatRepository.saveAll(seats);
    }

    private String calculateHmacSha256(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("0. Mandatory Secrets: App refuses to start in production without secrets")
    void testAppRefusesToStartWithoutSecrets() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(BookMyShowBeApplication.class)
                .withPropertyValues("spring.profiles.active=prod")
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Context must fail to start without secrets in prod profile");
                });
    }

    @Test
    @DisplayName("1. Invalid Signature Test: Rejected WITHOUT changing payment or booking status")
    void testInvalidSignatureDoesNotMarkPaymentFailed() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1"), testCustomer1);

        PaymentVerificationRequest badRequest = new PaymentVerificationRequest(
                orderResponse.razorpayOrderId(),
                "pay_dummy123",
                "invalid_bogus_signature_value"
        );

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bookingService.verifyAndConfirmPayment(badRequest, testCustomer1));

        assertEquals("Invalid payment signature", ex.getMessage());

        Payment payment = paymentRepository.findByRazorpayOrderId(orderResponse.razorpayOrderId()).orElseThrow();
        assertEquals(PaymentStatus.CREATED, payment.getStatus());

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.PENDING_PAYMENT, booking.getStatus());
    }

    @Test
    @DisplayName("2. Happy Path Verify: Valid signature and matching amount confirms booking")
    void testHappyPathVerify() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A2"), testCustomer1);

        String paymentId = "pay_valid_123";
        String orderId = orderResponse.razorpayOrderId();
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        PaymentVerificationRequest req = new PaymentVerificationRequest(orderId, paymentId, validSig);
        BookingResponse response = bookingService.verifyAndConfirmPayment(req, testCustomer1);

        assertEquals(BookingStatus.CONFIRMED, response.status());

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
        assertEquals(paymentId, payment.getRazorpayPaymentId());
    }

    @Test
    @DisplayName("3. Security: User B cannot verify User A's booking")
    void testUserBCannotVerifyUserABooking() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A3"), testCustomer1);

        String paymentId = "pay_valid_123";
        String orderId = orderResponse.razorpayOrderId();
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        PaymentVerificationRequest req = new PaymentVerificationRequest(orderId, paymentId, validSig);

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, () ->
                bookingService.verifyAndConfirmPayment(req, testCustomer2));

        assertTrue(ex.getMessage().contains("Booking not found for current user"));

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.CREATED, payment.getStatus());
    }

    @Test
    @DisplayName("4. Security: createBookingWithPayment creates booking strictly for authenticated user")
    void testCreateBookingUsesAuthenticatedCustomerOnly() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A4"), testCustomer2);

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(testCustomer2.getId(), booking.getCustomer().getId());
        assertEquals(testCustomer2.getEmail(), booking.getCustomerEmail());
    }

    @Test
    @DisplayName("5. Webhook Invalid Signature: Rejected with IllegalArgumentException")
    void testWebhookInvalidSignature() {
        String rawPayload = "{\"event\":\"order.paid\"}";
        String badSignature = "invalid_signature_hex";

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bookingService.processWebhook(rawPayload, badSignature));

        assertEquals("Invalid webhook signature", ex.getMessage());
    }

    @Test
    @DisplayName("6. Webhook Idempotent & Handles Duplicates / Unknown Orders")
    void testWebhookDuplicateAndUnknownOrders() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A5"), testCustomer1);

        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_wh_123";

        String rawPayload = "{\"event\":\"order.paid\",\"payload\":{\"order\":{\"entity\":{\"id\":\"" + orderId + "\",\"amount\":25000,\"currency\":\"INR\"}}," +
                "\"payment\":{\"entity\":{\"id\":\"" + paymentId + "\",\"order_id\":\"" + orderId + "\",\"amount\":25000,\"currency\":\"INR\"}}}}";
        String signature = calculateHmacSha256(rawPayload, webhookSecret);

        assertDoesNotThrow(() -> bookingService.processWebhook(rawPayload, signature));
        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());

        assertDoesNotThrow(() -> bookingService.processWebhook(rawPayload, signature));
        assertEquals(BookingStatus.CONFIRMED, bookingRepository.findById(orderResponse.bookingId()).orElseThrow().getStatus());

        String unknownPayload = "{\"event\":\"order.paid\",\"payload\":{\"order\":{\"entity\":{\"id\":\"order_unknown_999\",\"amount\":25000,\"currency\":\"INR\"}}}}";
        String unknownSig = calculateHmacSha256(unknownPayload, webhookSecret);
        assertDoesNotThrow(() -> bookingService.processWebhook(unknownPayload, unknownSig));
    }

    @Test
    @DisplayName("7. Late Payment on Expired Booking: Automatic Refund Processed")
    void testPaymentArrivingAfterExpiryTriggersAutoRefund() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A6"), testCustomer1);

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        booking.setBookedAt(LocalDateTime.now().minusMinutes(11));
        bookingRepository.save(booking);
        bookingService.expirePendingBookings();

        Booking expiredBooking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.EXPIRED, expiredBooking.getStatus());

        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_late_456";
        String rawPayload = "{\"event\":\"order.paid\",\"payload\":{\"order\":{\"entity\":{\"id\":\"" + orderId + "\",\"amount\":25000,\"currency\":\"INR\"}}," +
                "\"payment\":{\"entity\":{\"id\":\"" + paymentId + "\",\"order_id\":\"" + orderId + "\",\"amount\":25000,\"currency\":\"INR\"}}}}";
        String signature = calculateHmacSha256(rawPayload, webhookSecret);

        assertDoesNotThrow(() -> bookingService.processWebhook(rawPayload, signature));

        verify(razorpayClient.payments).refund(eq(paymentId), any(JSONObject.class));

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        assertEquals(BookingStatus.EXPIRED, expiredBooking.getStatus());
    }

    @Test
    @DisplayName("8. Failed Refund on Cancellation: Booking Marked REFUND_FAILED, Seats NOT Released")
    void testFailedRefundKeepsSeatsAndMarksRefundFailed() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A7"), testCustomer1);

        String paymentId = "pay_fail_refund_777";
        String orderId = orderResponse.razorpayOrderId();
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        bookingService.verifyAndConfirmPayment(new PaymentVerificationRequest(orderId, paymentId, validSig), testCustomer1);

        when(razorpayClient.payments.refund(eq(paymentId), any(JSONObject.class)))
                .thenThrow(new RazorpayException("Gateway refund gateway timeout"));

        int availableBeforeCancel = showRepository.findById(testShow.getId()).orElseThrow().getAvailableSeats();

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                bookingService.cancel(orderResponse.bookingId(), testCustomer1.getId()));
        assertTrue(ex.getMessage().contains("Refund failed"));

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.REFUND_FAILED, booking.getStatus());

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUND_FAILED, payment.getStatus());

        ShowSeat seatA7 = showSeatRepository.findByShowIdAndSeatLabel(testShow.getId(), "A7").orElseThrow();
        assertTrue(seatA7.isReserved());

        Show showAfter = showRepository.findById(testShow.getId()).orElseThrow();
        assertEquals(availableBeforeCancel, showAfter.getAvailableSeats());
    }

    @Test
    @DisplayName("9. payment.failed Recorded Without Releasing Seats, Followed by Successful Retry")
    void testPaymentFailedFollowedBySuccessfulRetry() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A8"), testCustomer1);

        String orderId = orderResponse.razorpayOrderId();

        // 1. payment.failed webhook arrives
        String failedPayload = "{\"event\":\"payment.failed\",\"payload\":{\"order\":{\"entity\":{\"id\":\"" + orderId + "\"}}}}";
        String failedSig = calculateHmacSha256(failedPayload, webhookSecret);

        assertDoesNotThrow(() -> bookingService.processWebhook(failedPayload, failedSig));

        // Payment status is FAILED, but booking is still PENDING_PAYMENT and seats NOT released
        Payment paymentAfterFail = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.FAILED, paymentAfterFail.getStatus());

        Booking bookingAfterFail = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.PENDING_PAYMENT, bookingAfterFail.getStatus());

        ShowSeat seatA8 = showSeatRepository.findByShowIdAndSeatLabel(testShow.getId(), "A8").orElseThrow();
        assertTrue(seatA8.isReserved(), "Seats must remain reserved for retry until expiry");

        // 2. Customer retries payment successfully
        String retryPaymentId = "pay_retry_success_888";
        String validSig = calculateHmacSha256(orderId + "|" + retryPaymentId, keySecret);

        PaymentVerificationRequest retryReq = new PaymentVerificationRequest(orderId, retryPaymentId, validSig);
        BookingResponse confirmed = bookingService.verifyAndConfirmPayment(retryReq, testCustomer1);

        assertEquals(BookingStatus.CONFIRMED, confirmed.status());
        Payment paymentAfterSuccess = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.SUCCESS, paymentAfterSuccess.getStatus());
        assertEquals(retryPaymentId, paymentAfterSuccess.getRazorpayPaymentId());
    }

    @Test
    @DisplayName("10. Amount and Currency Mismatch Rejected in Webhook and /verify, Marked NEEDS_REVIEW")
    void testAmountMismatchRejected() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A9"), testCustomer1);

        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_mismatch_111";

        // Webhook tries to confirm with tampered amount (100 paise instead of 25000 paise)
        String tamperedPayload = "{\"event\":\"order.paid\",\"payload\":{\"order\":{\"entity\":{\"id\":\"" + orderId + "\"}}," +
                "\"payment\":{\"entity\":{\"id\":\"" + paymentId + "\",\"order_id\":\"" + orderId + "\",\"amount\":100,\"currency\":\"INR\"}}}}";
        String sig = calculateHmacSha256(tamperedPayload, webhookSecret);

        bookingService.processWebhook(tamperedPayload, sig);

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.PENDING_PAYMENT, booking.getStatus());

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.NEEDS_REVIEW, payment.getStatus(), "Amount mismatch must be marked NEEDS_REVIEW");

        // Now test /verify when gateway returns mismatched amount (500 paise instead of 25000 paise)
        when(razorpayClient.payments.fetch(eq(paymentId))).thenAnswer(inv -> {
            JSONObject json = new JSONObject();
            json.put("id", paymentId);
            json.put("amount", 500L);
            json.put("currency", "INR");
            return new com.razorpay.Payment(json);
        });

        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);
        PaymentVerificationRequest verifyReq = new PaymentVerificationRequest(orderId, paymentId, validSig);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bookingService.verifyAndConfirmPayment(verifyReq, testCustomer1));
        assertTrue(ex.getMessage().contains("Paid amount or currency does not match"));

        Booking bookingStillPending = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.PENDING_PAYMENT, bookingStillPending.getStatus());

        Payment paymentAfterVerify = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.NEEDS_REVIEW, paymentAfterVerify.getStatus(), "Amount mismatch in /verify must be marked NEEDS_REVIEW");
    }

    @Test
    @DisplayName("11. REFUND_FAILED Retry: Successfully Refunds and Is Idempotent")
    void testRefundRetryIdempotent() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A10"), testCustomer1);

        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_for_failed_refund_222";
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        bookingService.verifyAndConfirmPayment(new PaymentVerificationRequest(orderId, paymentId, validSig), testCustomer1);

        // Fail initial refund
        when(razorpayClient.payments.refund(eq(paymentId), any(JSONObject.class)))
                .thenThrow(new RazorpayException("Simulated network failure on refund"));

        assertThrows(IllegalStateException.class, () ->
                bookingService.cancel(orderResponse.bookingId(), testCustomer1.getId()));

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUND_FAILED, payment.getStatus());
        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.REFUND_FAILED, booking.getStatus());

        // Now refund succeeds on retry
        when(razorpayClient.payments.refund(eq(paymentId), any(JSONObject.class))).thenAnswer(inv -> {
            JSONObject res = new JSONObject();
            res.put("id", "rfnd_retry_success_333");
            return new Refund(res);
        });

        int retriedCount = bookingService.retryFailedRefunds();
        assertEquals(1, retriedCount);

        Payment paymentRefunded = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, paymentRefunded.getStatus());

        Booking bookingCancelled = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.CANCELLED, bookingCancelled.getStatus());

        // Second retry must be idempotent (0 retried)
        int secondRetryCount = bookingService.retryFailedRefunds();
        assertEquals(0, secondRetryCount);
    }

    @Test
    @DisplayName("12. Admin Role Check: Normal USER receives 403 Forbidden on refund retry endpoint")
    @WithMockUser(username = "regular_user", roles = "USER")
    void testNormalUserGets403OnRefundRetry() throws Exception {
        mockMvc.perform(post("/api/v1/payments/refunds/retry"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("13. Admin Role Check: ADMIN receives 200 OK on refund retry endpoint")
    @WithMockUser(username = "admin_user", roles = "ADMIN")
    void testAdminUserGets200OnRefundRetry() throws Exception {
        mockMvc.perform(post("/api/v1/payments/refunds/retry"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("14. Retry Refund Skips Gateway Call If amount_refunded Already Covers Amount")
    void testRetryRefundSkipsIfAlreadyCoveredAtGateway() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1"), testCustomer1);

        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_already_refunded_gateway_555";
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        bookingService.verifyAndConfirmPayment(new PaymentVerificationRequest(orderId, paymentId, validSig), testCustomer1);

        // Fail initial refund to set status to REFUND_FAILED
        when(razorpayClient.payments.refund(eq(paymentId), any(JSONObject.class)))
                .thenThrow(new RazorpayException("First attempt failed"));

        assertThrows(IllegalStateException.class, () ->
                bookingService.cancel(orderResponse.bookingId(), testCustomer1.getId()));

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUND_FAILED, payment.getStatus());

        // Mock gateway returning that amount_refunded already covers the expected amount (25000 paise)
        when(razorpayClient.payments.fetch(eq(paymentId))).thenAnswer(inv -> {
            JSONObject res = new JSONObject();
            res.put("id", paymentId);
            res.put("amount", 25000L);
            res.put("amount_refunded", 25000L); // Gateway already refunded!
            res.put("currency", "INR");
            return new com.razorpay.Payment(res);
        });

        // Reset mock refund interactions
        clearInvocations(razorpayClient.payments);

        int count = bookingService.retryFailedRefunds();
        assertEquals(1, count);

        // Verify Razorpay refund was NOT called since amount_refunded was already sufficient
        verify(razorpayClient.payments, never()).refund(anyString(), any(JSONObject.class));

        Payment updatedPayment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, updatedPayment.getStatus());

        Booking updatedBooking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.CANCELLED, updatedBooking.getStatus());
    }

    @Test
    @DisplayName("15. Registration Role Security: Signup body specifying role 'ADMIN' is forced to ROLE_CUSTOMER")
    void testSignupIgnoresRoleAndForcesCustomer() throws Exception {
        String randomEmail = "attacker_" + System.currentTimeMillis() + "@test.com";
        String signupJson = """
                {
                    "name": "Attacker",
                    "email": "%s",
                    "phone": "9876543210",
                    "password": "secretPassword123",
                    "role": "ADMIN"
                }
                """.formatted(randomEmail);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/register")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(signupJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.role").value("ROLE_CUSTOMER"));

        Customer saved = customerRepository.findByEmail(randomEmail).orElseThrow();
        assertEquals("ROLE_CUSTOMER", saved.getRole(), "Saved customer must have role ROLE_CUSTOMER");
        assertTrue(saved.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN")),
                "Customer must NOT possess ROLE_ADMIN authority");
    }

    @Test
    @DisplayName("16. Bookings Isolation: GET /api/v1/bookings/me returns only current user bookings and user B cannot read user A bookings")
    void testUserBCannotReadUserABookingsViaBookingsMe() throws Exception {
        // Create a booking for User A (testCustomer1)
        PaymentOrderResponse orderA = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A2"), testCustomer1);

        // User B (testCustomer2) calls /api/v1/bookings/me
        String tokenB = jwtService.generateToken(testCustomer2);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/me")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[*].id", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(orderA.bookingId().intValue()))));

        // User A (testCustomer1) calls /api/v1/bookings/me
        String tokenA = jwtService.generateToken(testCustomer1);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/me")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(orderA.bookingId().intValue())));

        // Unauthenticated call must be rejected with 401 and ApiError JSON shape
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/me"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value(401))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.error").value("Unauthorized"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.path").value("/api/v1/bookings/me"));
    }

    @Test
    @DisplayName("17. Server Expiry Timestamp: create-order and BookingResponse include ISO 8601 expiresAt")
    void testPendingPaymentBookingIncludesExpiresAt() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A3"), testCustomer1);

        assertNotNull(orderResponse.expiresAt(), "PaymentOrderResponse must include server expiresAt");
        assertTrue(orderResponse.expiresAt().endsWith("Z") || orderResponse.expiresAt().contains("+") || orderResponse.expiresAt().contains("T"),
                "expiresAt must be in ISO 8601 format");

        BookingResponse booking = bookingService.find(orderResponse.bookingId(), testCustomer1);
        assertEquals(BookingStatus.PENDING_PAYMENT, booking.status());
        assertNotNull(booking.expiresAt(), "BookingResponse for PENDING_PAYMENT must include expiresAt");
    }

    @Test
    @DisplayName("18. Create Order: profileId is optional in request body and ignored in favor of JWT customer")
    void testCreateOrderWithOptionalProfileId() throws Exception {
        String tokenA = jwtService.generateToken(testCustomer1);
        String requestJson = """
                {
                    "seatLabels": ["A4"]
                }
                """;

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/payments/create-order?showId=" + testShow.getId())
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.bookingId").exists())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.expiresAt").exists());
    }

    @Test
    @DisplayName("19. Unpaid Booking Endpoint Gone: POST /api/v1/bookings/shows/{showId} returns 404/405")
    void testUnpaidBookingEndpointIsGone() throws Exception {
        String tokenA = jwtService.generateToken(testCustomer1);
        String requestJson = """
                {
                    "seatLabels": ["A5"]
                }
                """;

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bookings/shows/" + testShow.getId())
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
    }

    @Test
    @DisplayName("20. Booking Ownership: GET /api/v1/bookings/{id} allows owner and admin, returns 404 for non-owner")
    void testBookingOwnershipAccess() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A5"), testCustomer1);
        Long bookingId = orderResponse.bookingId();

        String tokenOwner = jwtService.generateToken(testCustomer1);
        String tokenNonOwner = jwtService.generateToken(testCustomer2);

        Customer adminUser = customerRepository.save(new Customer("Admin User", "admin_sec@test.com", "9999988888", "adminPass123", "ROLE_ADMIN"));
        String tokenAdmin = jwtService.generateToken(adminUser);

        // Non-owner gets 404
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/" + bookingId)
                        .header("Authorization", "Bearer " + tokenNonOwner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());

        // Owner gets 200
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/" + bookingId)
                        .header("Authorization", "Bearer " + tokenOwner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id").value(bookingId.intValue()));

        // Admin gets 200
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/" + bookingId)
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id").value(bookingId.intValue()));
    }

    @Test
    @DisplayName("21. Movie Endpoints: Customer gets 403 on POST/DELETE, Admin succeeds with validated DTO, GET is public")
    void testMovieEndpointsAuthorization() throws Exception {
        String tokenCustomer = jwtService.generateToken(testCustomer1);
        Customer adminUser = customerRepository.save(new Customer("Movie Admin", "admin_movie@test.com", "9999977777", "adminPass123", "ROLE_ADMIN"));
        String tokenAdmin = jwtService.generateToken(adminUser);

        String movieJson = """
                {
                    "title": "Interstellar",
                    "language": "English",
                    "genre": "Sci-Fi",
                    "durationMinutes": 169,
                    "certificate": "UA",
                    "description": "Space exploration"
                }
                """;

        // Customer gets 403 on POST
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/movies")
                        .header("Authorization", "Bearer " + tokenCustomer)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(movieJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());

        // Customer gets 403 on DELETE
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/movies/1")
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());

        // Admin succeeds on POST
        String responseContent = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/movies")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(movieJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.title").value("Interstellar"))
                .andReturn().getResponse().getContentAsString();

        org.json.JSONObject createdMovie = new org.json.JSONObject(responseContent);
        long createdId = createdMovie.getLong("id");

        // Public GET succeeds
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/movies/" + createdId))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.title").value("Interstellar"));

        // Admin succeeds on DELETE
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/movies/" + createdId)
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
    }

    @Test
    @DisplayName("22. Profiles Endpoints Removed: /api/v1/profiles/** is gone")
    void testProfileEndpointsAreGone() throws Exception {
        String profileJson = """
                {
                    "name": "Ghost Profile",
                    "email": "ghost@test.com",
                    "phone": "9999900000"
                }
                """;

        // Unauthenticated calls to removed profile paths must be rejected with 401
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/profiles")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(profileJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/profiles/login?identifier=ghost@test.com"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    @DisplayName("23. Password Length: Registration rejects passwords shorter than 8 characters")
    void testRegisterPasswordMinLength() throws Exception {
        String shortPasswordJson = """
                {
                    "name": "Short Pass User",
                    "email": "shortpass@test.com",
                    "phone": "9876543211",
                    "password": "short7"
                }
                """;

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/register")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(shortPasswordJson))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    @DisplayName("24. Concurrency: Only 1 of N concurrent buyers acquires the same seat")
    void testConcurrentBuyersOnlyOneGetsSeat() throws Exception {
        int threadCount = 10;
        List<Customer> buyers = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            String email = "concurrent_buyer_" + i + "_" + System.nanoTime() + "@test.com";
            String phone = String.format("98000000%02d", i);
            buyers.add(customerRepository.save(new Customer("Buyer " + i, email, phone, "pass12345")));
        }

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger seatUnavailableCount = new AtomicInteger(0);
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final Customer buyer = buyers.get(i);
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    bookingService.createBookingWithPayment(testShow.getId(), List.of("A1"), buyer);
                    successCount.incrementAndGet();
                } catch (SeatUnavailableException e) {
                    seatUnavailableCount.incrementAndGet();
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "All worker threads should be ready");
        startLatch.countDown();
        assertTrue(doneLatch.await(15, TimeUnit.SECONDS), "All worker threads should finish");
        executor.shutdownNow();

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors: " + unexpectedErrors);
        assertEquals(1, successCount.get(), "Exactly one concurrent buyer must succeed");
        assertEquals(threadCount - 1, seatUnavailableCount.get(), "All other buyers must fail with SeatUnavailableException");

        ShowSeat seatA1 = showSeatRepository.findByShowIdAndSeatLabel(testShow.getId(), "A1").orElseThrow();
        assertTrue(seatA1.isReserved(), "Seat A1 must be reserved");

        Show updatedShow = showRepository.findById(testShow.getId()).orElseThrow();
        assertEquals(9, updatedShow.getAvailableSeats(), "Available seats must decrement by exactly 1");
        assertEquals(1, bookingRepository.count(), "Exactly one booking must be persisted");
    }

    @Test
    @DisplayName("25. Security: Mock signature sig_mock_dev is rejected outside dev profile")
    void testMockSignatureRejectedOutsideDevProfile() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1"), testCustomer1);

        PaymentVerificationRequest mockReq = new PaymentVerificationRequest(
                orderResponse.razorpayOrderId(),
                "pay_mock_123",
                "sig_mock_dev"
        );

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bookingService.verifyAndConfirmPayment(mockReq, testCustomer1));
        assertEquals("Invalid payment signature", ex.getMessage());

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        assertEquals(BookingStatus.PENDING_PAYMENT, booking.getStatus());
    }

    @Test
    @DisplayName("26. Verify Mismatch Persists NEEDS_REVIEW Without Rollback")
    void testVerifyMismatchPersistsNeedsReviewOnFreshPayment() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A2"), testCustomer1);
        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_fresh_mismatch_999";

        when(razorpayClient.payments.fetch(eq(paymentId))).thenAnswer(inv -> {
            JSONObject json = new JSONObject();
            json.put("id", paymentId);
            json.put("amount", 100L);
            json.put("currency", "INR");
            return new com.razorpay.Payment(json);
        });

        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);
        PaymentVerificationRequest req = new PaymentVerificationRequest(orderId, paymentId, validSig);

        assertThrows(IllegalArgumentException.class, () ->
                bookingService.verifyAndConfirmPayment(req, testCustomer1));

        Payment payment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        assertEquals(PaymentStatus.NEEDS_REVIEW, payment.getStatus());
    }

    @Test
    @DisplayName("27. ShowResponse Reports Actual availableSeats and Cancel Rejects EXPIRED")
    void testShowResponseAvailableSeatsAndCancelExpiredRejected() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A3", "A4"), testCustomer1);

        Show updatedShow = showRepository.findShowWithDetails(testShow.getId()).orElseThrow();
        var showDto = com.cfs.BookMyShowBE.dto.ShowResponse.from(updatedShow, List.of("A1", "A2"));
        assertEquals(10, showDto.totalSeats());
        assertEquals(8, showDto.availableSeats());

        Booking booking = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        booking.setBookedAt(LocalDateTime.now().minusMinutes(11));
        bookingRepository.save(booking);
        bookingService.expirePendingBookings();

        assertThrows(IllegalStateException.class, () ->
                bookingService.cancel(orderResponse.bookingId(), testCustomer1.getId()));
    }

    @Test
    @DisplayName("28. Unexpected Exception: Returns generic 500 with correlation id and never leaks exception text")
    void testUnexpectedExceptionReturnsGenericBodyWithoutLeak() throws Exception {
        String secretMessage = "internal-db-connection-string-leak";
        when(razorpayClient.orders.create(any(JSONObject.class)))
                .thenThrow(new RuntimeException(secretMessage));

        String token = jwtService.generateToken(testCustomer1);
        mockMvc.perform(post("/api/v1/payments/create-order?showId=" + testShow.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"seatLabels\":[\"A5\"]}"))
                .andExpect(status().isInternalServerError())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value(500))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message",
                        org.hamcrest.Matchers.containsString("Internal server error (ref: ")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(secretMessage))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("RuntimeException"))));
    }

    @Test
    @DisplayName("29. Batch Seat Query: CatalogService.shows returns identical available seats as per-show queries")
    void testBatchSeatQueryMatchesPerShowQuery() {
        Movie movie = testShow.getMovie();
        Theatre theatre = testShow.getTheatre();
        Show secondShow = showRepository.save(new Show(
                movie, theatre,
                testShow.getStartsAt().toLocalDate().atTime(18, 0),
                testShow.getStartsAt().toLocalDate().atTime(20, 30),
                new BigDecimal("300.00"), 3
        ));
        ShowSeat b1 = new ShowSeat(secondShow, "B1");
        ShowSeat b2 = new ShowSeat(secondShow, "B2");
        b2.reserve();
        ShowSeat b3 = new ShowSeat(secondShow, "B3");
        showSeatRepository.saveAll(List.of(b1, b2, b3));

        // Reserve one seat in testShow
        bookingService.createBookingWithPayment(testShow.getId(), List.of("A1"), testCustomer1);

        var shows = catalogService.shows("Bangalore", testShow.getStartsAt().toLocalDate());
        assertTrue(shows.size() >= 2);
        for (var showDto : shows) {
            List<String> expected = showSeatRepository.findAvailableSeats(showDto.id());
            assertEquals(expected, showDto.availableSeatsLabels(),
                    "Batch seat lookup must match per-show query for show " + showDto.id());
        }
    }

    @Test
    @DisplayName("30. Bookings Pagination: GET /bookings/me returns newest-first slice, X-Total-Count, and caps size at 100")
    void testBookingsMePaginationOrderAndMaxSizeCap() throws Exception {
        Booking b1 = new Booking(testShow, testCustomer1, new BigDecimal("250.00"), List.of("A1"), BookingStatus.CONFIRMED);
        b1.setBookedAt(LocalDateTime.now().minusMinutes(30));
        b1 = bookingRepository.save(b1);

        Booking b2 = new Booking(testShow, testCustomer1, new BigDecimal("250.00"), List.of("A2"), BookingStatus.CONFIRMED);
        b2.setBookedAt(LocalDateTime.now().minusMinutes(20));
        b2 = bookingRepository.save(b2);

        Booking b3 = new Booking(testShow, testCustomer1, new BigDecimal("250.00"), List.of("A3"), BookingStatus.CONFIRMED);
        b3.setBookedAt(LocalDateTime.now().minusMinutes(10));
        b3 = bookingRepository.save(b3);

        String token = jwtService.generateToken(testCustomer1);

        // Page 0, size 2 -> newest first [b3, b2], X-Total-Count = 3
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/me?page=0&size=2")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Total-Count", "3"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].id").value(b3.getId().intValue()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[1].id").value(b2.getId().intValue()));

        // Page 1, size 2 -> [b1]
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/bookings/me?page=1&size=2")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Total-Count", "3"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(1))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].id").value(b1.getId().intValue()));

        // Size above 100 is capped at 100
        var cappedPage = bookingService.findByProfileId(testCustomer1.getId(), 0, 500);
        assertEquals(100, cappedPage.getSize(), "Page size above 100 must be capped at 100");
    }

    @Test
    @DisplayName("31. Expiry Guard: Confirmed booking is skipped by expiry")
    void testConfirmedBookingSkippedByExpiry() {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1"), testCustomer1);
        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_confirmed_skip_123";
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        bookingService.verifyAndConfirmPayment(new PaymentVerificationRequest(orderId, paymentId, validSig), testCustomer1);

        Booking confirmed = bookingRepository.findById(orderResponse.bookingId()).orElseThrow();
        confirmed.setBookedAt(LocalDateTime.now().minusMinutes(15));
        bookingRepository.save(confirmed);

        boolean expired = bookingExpiryWorker.expireSingleBooking(confirmed.getId(), LocalDateTime.now().minusMinutes(10));
        assertFalse(expired, "Confirmed booking must be skipped by expiry");
        bookingService.expirePendingBookings();

        Booking after = bookingRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(BookingStatus.CONFIRMED, after.getStatus());
        assertTrue(showSeatRepository.findByShowIdAndSeatLabel(testShow.getId(), "A1").orElseThrow().isReserved());
        assertEquals(9, showRepository.findById(testShow.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    @DisplayName("32. Concurrency: Expiry vs Verify on same booking gives exactly one winner and consistent seats")
    void testConcurrentExpiryVsVerifyExactlyOneWinner() throws Exception {
        PaymentOrderResponse orderResponse = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A1"), testCustomer1);
        Long bookingId = orderResponse.bookingId();
        String orderId = orderResponse.razorpayOrderId();
        String paymentId = "pay_race_expiry_verify_999";
        String validSig = calculateHmacSha256(orderId + "|" + paymentId, keySecret);

        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        booking.setBookedAt(LocalDateTime.now().minusMinutes(15));
        bookingRepository.save(booking);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);

        AtomicInteger expiryWon = new AtomicInteger(0);
        AtomicInteger verifyWon = new AtomicInteger(0);
        AtomicInteger verifyRejectedAsExpired = new AtomicInteger(0);
        List<Throwable> unexpected = new CopyOnWriteArrayList<>();

        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(10);

        executor.submit(() -> {
            ready.countDown();
            try {
                start.await();
                if (bookingExpiryWorker.expireSingleBooking(bookingId, cutoff)) {
                    expiryWon.incrementAndGet();
                }
            } catch (Throwable t) {
                unexpected.add(t);
            } finally {
                done.countDown();
            }
        });

        executor.submit(() -> {
            ready.countDown();
            try {
                start.await();
                bookingService.verifyAndConfirmPayment(
                        new PaymentVerificationRequest(orderId, paymentId, validSig), testCustomer1);
                verifyWon.incrementAndGet();
            } catch (IllegalStateException e) {
                if (e.getMessage() != null && e.getMessage().contains("EXPIRED")) {
                    verifyRejectedAsExpired.incrementAndGet();
                } else {
                    unexpected.add(e);
                }
            } catch (Throwable t) {
                unexpected.add(t);
            } finally {
                done.countDown();
            }
        });

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        assertTrue(done.await(15, TimeUnit.SECONDS));
        executor.shutdownNow();

        assertTrue(unexpected.isEmpty(), "Unexpected errors: " + unexpected);
        assertEquals(1, expiryWon.get() + verifyWon.get(), "Exactly one of expiry or verify must win");

        Booking finalBooking = bookingRepository.findById(bookingId).orElseThrow();
        Payment finalPayment = paymentRepository.findByRazorpayOrderId(orderId).orElseThrow();
        Show finalShow = showRepository.findById(testShow.getId()).orElseThrow();
        ShowSeat seatA1 = showSeatRepository.findByShowIdAndSeatLabel(testShow.getId(), "A1").orElseThrow();

        assertTrue(finalShow.getAvailableSeats() <= finalShow.getTotalSeats(),
                "availableSeats must never exceed totalSeats");

        if (verifyWon.get() == 1) {
            assertEquals(BookingStatus.CONFIRMED, finalBooking.getStatus());
            assertEquals(PaymentStatus.SUCCESS, finalPayment.getStatus());
            assertTrue(seatA1.isReserved());
            assertEquals(9, finalShow.getAvailableSeats());
        } else {
            assertEquals(1, verifyRejectedAsExpired.get());
            assertEquals(BookingStatus.EXPIRED, finalBooking.getStatus());
            assertEquals(PaymentStatus.REFUNDED, finalPayment.getStatus());
            assertFalse(seatA1.isReserved());
            assertEquals(10, finalShow.getAvailableSeats());
        }
    }

    @Test
    @DisplayName("34. Resume Payment: owner can resume PENDING_PAYMENT order; non-owner and confirmed bookings are rejected")
    void testResumePaymentForPendingBooking() throws Exception {
        PaymentOrderResponse created = bookingService.createBookingWithPayment(
                testShow.getId(), List.of("A5"), testCustomer1);

        String tokenOwner = jwtService.generateToken(testCustomer1);
        String tokenOther = jwtService.generateToken(testCustomer2);

        // Non-owner cannot resume
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/payments/resume/" + created.bookingId())
                        .header("Authorization", "Bearer " + tokenOther))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());

        // Owner gets same Razorpay order back
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/payments/resume/" + created.bookingId())
                        .header("Authorization", "Bearer " + tokenOwner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.bookingId").value(created.bookingId()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.razorpayOrderId").value(created.razorpayOrderId()));

        // Confirm booking, then resume must fail
        String paymentId = "pay_resume_1";
        String validSig = calculateHmacSha256(created.razorpayOrderId() + "|" + paymentId, keySecret);
        bookingService.verifyAndConfirmPayment(
                new PaymentVerificationRequest(created.razorpayOrderId(), paymentId, validSig),
                testCustomer1);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/payments/resume/" + created.bookingId())
                        .header("Authorization", "Bearer " + tokenOwner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
    }

    @Test
    @DisplayName("35. Movies Pagination: GET /api/movies supports page/size and X-Total-Count")
    void testGetAllMoviesPagination() throws Exception {
        movieRepository.save(new Movie("Pagination Movie A", "English", "Drama", 110, "UA", "Desc A", "", ""));
        movieRepository.save(new Movie("Pagination Movie B", "Hindi", "Action", 125, "UA", "Desc B", "", ""));

        long total = movieRepository.count();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/movies?page=0&size=2"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Total-Count", String.valueOf(total)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("36. Past Shows: Rejects booking & payment order creation with 409 and hides past shows from catalog")
    void testPastShowRejectedAndHiddenFromCatalog() throws Exception {
        Movie movie = testShow.getMovie();
        Theatre theatre = testShow.getTheatre();
        LocalDateTime pastStart = LocalDateTime.now().minusHours(2);
        Show pastShow = showRepository.save(new Show(
                movie, theatre, pastStart, pastStart.plusHours(2), new BigDecimal("250.00"), 5));
        showSeatRepository.save(new ShowSeat(pastShow, "B1"));

        String token = jwtService.generateToken(testCustomer1);

        // Booking / payment order creation for past show must fail with 409 Conflict
        mockMvc.perform(post("/api/v1/payments/create-order?showId=" + pastShow.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"seatLabels\":[\"B1\"]}"))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message")
                        .value("Cannot book a show that has already started"));

        // Seat B1 must remain unreserved
        ShowSeat seatB1 = showSeatRepository.findByShowIdAndSeatLabel(pastShow.getId(), "B1").orElseThrow();
        assertFalse(seatB1.isReserved(), "Past show seat must not be reserved");

        // Catalog must hide the past show on that date
        var catalogShows = catalogService.shows("Bangalore", pastStart.toLocalDate());
        assertTrue(catalogShows.stream().noneMatch(s -> s.id().equals(pastShow.getId())),
                "Catalog must hide shows whose start time is in the past");
    }
}
