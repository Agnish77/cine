package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.dto.BookingResponse;
import com.cfs.BookMyShowBE.dto.CreateBookingRequest;
import com.cfs.BookMyShowBE.dto.PaymentOrderResponse;
import com.cfs.BookMyShowBE.dto.PaymentVerificationRequest;
import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Payment;
import com.cfs.BookMyShowBE.entity.PaymentStatus;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.repository.BookingRepository;
import com.cfs.BookMyShowBE.repository.CustomerRepository;
import com.cfs.BookMyShowBE.repository.PaymentRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import com.razorpay.RazorpayException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final PaymentRepository paymentRepository;
    private final RazorpayService razorpayService;
    private final BookingExpiryWorker bookingExpiryWorker;
    private final SeatWaitlistService seatWaitlistService;

    public BookingService(ShowRepository showRepository,
            ShowSeatRepository showSeatRepository,
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            PaymentRepository paymentRepository,
            RazorpayService razorpayService,
            BookingExpiryWorker bookingExpiryWorker,
            SeatWaitlistService seatWaitlistService) {
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.paymentRepository = paymentRepository;
        this.razorpayService = razorpayService;
        this.bookingExpiryWorker = bookingExpiryWorker;
        this.seatWaitlistService = seatWaitlistService;
    }

    /**
     * Initiates a booking in PENDING_PAYMENT state and creates a Razorpay order.
     * Computes the amount on server using BigDecimal converted to paise via
     * longValueExact().
     */
    @Transactional
    public PaymentOrderResponse createBookingWithPayment(Long showId, List<String> seatLabels, Customer customer) {
        if (customer == null || customer.getId() == null) {
            throw new ResourceNotFoundException("Authenticated customer required");
        }

        Show show = showRepository.findById(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show Not Found"));

        if (show.getStartsAt() != null && !show.getStartsAt().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException("Cannot book a show that has already started");
        }

        List<String> labels = normalizeSeats(seatLabels);
        reserveSeatsInternal(show, labels);

        BigDecimal totalAmount = calculateAmount(show, labels.size());
        Booking booking = new Booking(show, customer, totalAmount, labels, BookingStatus.PENDING_PAYMENT);
        booking = bookingRepository.save(booking);

        try {
            String receipt = "rcpt_bms_" + booking.getId();
            String razorpayOrderId = razorpayService.createOrder(totalAmount, receipt);

            Payment payment = new Payment(booking, razorpayOrderId, totalAmount, razorpayService.getCurrency());
            paymentRepository.save(payment);

            return buildPaymentOrderResponse(booking, razorpayOrderId);
        } catch (RazorpayException e) {
            log.error("Failed to create Razorpay order for booking {}: {}", booking.getId(), e.getMessage());
            throw new IllegalStateException("Failed to initiate payment: " + e.getMessage(), e);
        }
    }

    /**
     * Resumes payment for an existing PENDING_PAYMENT booking owned by the
     * authenticated customer.
     */
    @Transactional
    public PaymentOrderResponse resumePayment(Long bookingId, Customer currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new ResourceNotFoundException("Authenticated customer required");
        }

        // Canonical lock order: Booking -> Payment
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (booking.getCustomer() == null || !booking.getCustomer().getId().equals(currentUser.getId())) {
            throw new ResourceNotFoundException("Booking not found for current user");
        }

        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new IllegalStateException(
                    "Only pending bookings can be paid (current status: " + booking.getStatus() + ")");
        }

        if (booking.getShow() != null && booking.getShow().getStartsAt() != null
                && !booking.getShow().getStartsAt().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException("Cannot pay for a show that has already started");
        }

        if (booking.getBookedAt() != null && booking.getBookedAt().plusMinutes(10).isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Booking hold has expired. Please select seats again.");
        }

        Payment existingPayment = paymentRepository.findForUpdateByBookingId(bookingId).orElse(null);
        if (existingPayment != null && existingPayment.getRazorpayOrderId() != null) {
            return buildPaymentOrderResponse(booking, existingPayment.getRazorpayOrderId());
        }

        try {
            String receipt = "rcpt_bms_" + booking.getId();
            String razorpayOrderId = razorpayService.createOrder(booking.getTotalAmount(), receipt);
            Payment payment = new Payment(booking, razorpayOrderId, booking.getTotalAmount(),
                    razorpayService.getCurrency());
            paymentRepository.save(payment);
            return buildPaymentOrderResponse(booking, razorpayOrderId);
        } catch (RazorpayException e) {
            log.error("Failed to resume Razorpay order for booking {}: {}", booking.getId(), e.getMessage());
            throw new IllegalStateException("Failed to initiate payment: " + e.getMessage(), e);
        }
    }

    private PaymentOrderResponse buildPaymentOrderResponse(Booking booking, String razorpayOrderId) {
        BigDecimal totalAmount = booking.getTotalAmount();
        long amountPaise = totalAmount.multiply(HUNDRED)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact();

        String expiresAt = booking.getBookedAt() != null
                ? booking.getBookedAt().plusMinutes(10).atZone(java.time.ZoneId.systemDefault()).toInstant().toString()
                : null;

        return new PaymentOrderResponse(
                booking.getId(),
                razorpayOrderId,
                totalAmount,
                amountPaise,
                razorpayService.getCurrency(),
                razorpayService.getKeyId(),
                expiresAt);
    }

    /**
     * Verifies payment signature and confirms booking idempotently under lock.
     * An invalid signature rejects the request WITHOUT modifying payment or booking
     * status.
     * If payment arrives after booking was EXPIRED, an automatic refund is issued.
     */
    @Transactional(noRollbackFor = { IllegalArgumentException.class, IllegalStateException.class })
    public BookingResponse verifyAndConfirmPayment(PaymentVerificationRequest request, Customer currentUser) {
        Payment lookup = paymentRepository.findByRazorpayOrderId(request.razorpayOrderId())
                .orElseThrow(
                        () -> new ResourceNotFoundException("Payment order not found: " + request.razorpayOrderId()));

        // Canonical lock order: Booking -> Payment
        Booking booking = bookingRepository.findByIdForUpdate(lookup.getBooking().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        Payment payment = paymentRepository.findForUpdateByRazorpayOrderId(request.razorpayOrderId())
                .orElseThrow(
                        () -> new ResourceNotFoundException("Payment order not found: " + request.razorpayOrderId()));

        // Verify booking belongs to the authenticated customer
        if (currentUser != null
                && (booking.getCustomer() == null || !booking.getCustomer().getId().equals(currentUser.getId()))) {
            throw new ResourceNotFoundException("Booking not found for current user");
        }

        // Idempotency check: if already confirmed, do not re-confirm
        if (payment.getStatus() == PaymentStatus.SUCCESS && booking.getStatus() == BookingStatus.CONFIRMED) {
            log.info("Payment order {} already successfully confirmed. Returning booking {}.",
                    request.razorpayOrderId(), booking.getId());
            return BookingResponse.from(booking);
        }

        // Handle payment arriving after expiry: Automatic Refund
        if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
            boolean validSig = razorpayService.verifyPaymentSignature(
                    request.razorpayOrderId(),
                    request.razorpayPaymentId(),
                    request.razorpaySignature());
            if (validSig && payment.getStatus() != PaymentStatus.REFUNDED) {
                try {
                    razorpayService.refundPayment(request.razorpayPaymentId(), payment.getAmount());
                    payment.setRazorpayPaymentId(request.razorpayPaymentId());
                    payment.setRazorpaySignature(request.razorpaySignature());
                    payment.markRefunded();
                    paymentRepository.save(payment);
                    log.warn("Payment arrived after booking {} was {}. Automatic refund initiated for payment {}.",
                            booking.getId(), booking.getStatus(), request.razorpayPaymentId());
                } catch (RazorpayException e) {
                    payment.setStatus(PaymentStatus.REFUND_FAILED);
                    paymentRepository.save(payment);
                    log.error("Automatic refund failed for late payment {} on booking {}: {}",
                            request.razorpayPaymentId(), booking.getId(), e.getMessage());
                }
            }
            throw new IllegalStateException(
                    "Booking has " + booking.getStatus() + ". An automatic refund has been processed.");
        }

        // Verify signature: if invalid, reject WITHOUT modifying payment or booking
        // status
        boolean validSignature = razorpayService.verifyPaymentSignature(
                request.razorpayOrderId(),
                request.razorpayPaymentId(),
                request.razorpaySignature());

        if (!validSignature) {
            log.warn("Invalid signature for payment order {}. Rejecting without modifying status.",
                    request.razorpayOrderId());
            throw new IllegalArgumentException("Invalid payment signature");
        }

        // Verify paid amount and currency with gateway
        try {
            com.razorpay.Payment rzpPayment = razorpayService.fetchPayment(request.razorpayPaymentId());
            if (rzpPayment != null) {
                long expectedPaise = payment.getAmount().multiply(HUNDRED)
                        .setScale(0, RoundingMode.UNNECESSARY)
                        .longValueExact();

                Number rzpAmountNum = (Number) rzpPayment.get("amount");
                long rzpAmount = rzpAmountNum != null ? rzpAmountNum.longValue() : -1;
                String rzpCurrency = (String) rzpPayment.get("currency");

                if (rzpAmount != expectedPaise || !payment.getCurrency().equalsIgnoreCase(rzpCurrency)) {
                    log.error(
                            "Amount or currency mismatch on /verify for order {}. Expected {} {}, got {} {}. Marking NEEDS_REVIEW.",
                            request.razorpayOrderId(), expectedPaise, payment.getCurrency(), rzpAmount, rzpCurrency);
                    payment.setStatus(PaymentStatus.NEEDS_REVIEW);
                    paymentRepository.save(payment);
                    throw new IllegalArgumentException("Paid amount or currency does not match booking order");
                }
            }
        } catch (RazorpayException e) {
            log.error("Failed to verify payment details with Razorpay: {}", e.getMessage());
            throw new IllegalStateException("Failed to verify payment with gateway: " + e.getMessage(), e);
        }

        // Signature and amount valid: mark SUCCESS and confirm booking
        payment.markSuccess(request.razorpayPaymentId(), request.razorpaySignature());
        booking.confirm();

        paymentRepository.save(payment);
        bookingRepository.save(booking);

        log.info("Payment verified and booking {} confirmed successfully.", booking.getId());
        return BookingResponse.from(booking);
    }

    /**
     * Handles webhook callbacks idempotently under lock.
     * Looks up booking from the database via razorpay_order_id, never from payload
     * fields.
     * Returns normally (HTTP 200) for duplicates and unknown orders.
     */
    @Transactional
    public void processWebhook(String rawPayload, String signature) {
        if (!razorpayService.verifyWebhookSignature(rawPayload, signature)) {
            throw new IllegalArgumentException("Invalid webhook signature");
        }

        JSONObject json = new JSONObject(rawPayload);
        String event = json.optString("event");
        JSONObject payloadObj = json.optJSONObject("payload");

        String orderId = null;
        String paymentId = null;

        if (payloadObj != null) {
            JSONObject paymentObj = payloadObj.optJSONObject("payment");
            if (paymentObj != null) {
                JSONObject entity = paymentObj.optJSONObject("entity");
                if (entity != null) {
                    orderId = entity.optString("order_id", null);
                    paymentId = entity.optString("id", null);
                }
            }
            if (orderId == null) {
                JSONObject orderObj = payloadObj.optJSONObject("order");
                if (orderObj != null) {
                    JSONObject entity = orderObj.optJSONObject("entity");
                    if (entity != null) {
                        orderId = entity.optString("id", null);
                    }
                }
            }
        }

        if (orderId == null || orderId.isBlank()) {
            log.warn("Webhook event '{}' ignored: order_id not found in payload", event);
            return; // 200 OK for unknown/unparseable orderId
        }

        // Lookup from stored razorpay_order_id in our database, then lock Booking ->
        // Payment
        final String resolvedOrderId = orderId;
        Optional<Payment> lookupOpt = paymentRepository.findByRazorpayOrderId(resolvedOrderId);
        if (lookupOpt.isEmpty()) {
            log.warn("Webhook event '{}' ignored: unknown order {} not found in database", event, resolvedOrderId);
            return; // 200 OK for unknown orders
        }

        Booking booking = bookingRepository.findByIdForUpdate(lookupOpt.get().getBooking().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        Payment payment = paymentRepository.findForUpdateByRazorpayOrderId(resolvedOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment order not found: " + resolvedOrderId));

        if ("order.paid".equals(event) || "payment.captured".equals(event)) {
            // Idempotency: return 200 if already processed
            if (payment.getStatus() == PaymentStatus.SUCCESS && booking.getStatus() == BookingStatus.CONFIRMED) {
                log.info("Webhook duplicate event '{}' ignored for order {}", event, orderId);
                return;
            }

            // Verify payload amount and currency against stored payment
            long expectedPaise = payment.getAmount().multiply(HUNDRED)
                    .setScale(0, RoundingMode.UNNECESSARY)
                    .longValueExact();

            long payloadAmount = -1;
            String payloadCurrency = null;

            if (payloadObj != null) {
                JSONObject paymentObj = payloadObj.optJSONObject("payment");
                if (paymentObj != null) {
                    JSONObject entity = paymentObj.optJSONObject("entity");
                    if (entity != null) {
                        payloadAmount = entity.optLong("amount", -1);
                        payloadCurrency = entity.optString("currency", null);
                    }
                }
                if (payloadAmount == -1) {
                    JSONObject orderObj = payloadObj.optJSONObject("order");
                    if (orderObj != null) {
                        JSONObject entity = orderObj.optJSONObject("entity");
                        if (entity != null) {
                            payloadAmount = entity.optLong("amount", -1);
                            payloadCurrency = entity.optString("currency", null);
                        }
                    }
                }
            }

            if (payloadAmount != -1 && (payloadAmount != expectedPaise
                    || (payloadCurrency != null && !payment.getCurrency().equalsIgnoreCase(payloadCurrency)))) {
                log.error(
                        "Webhook amount/currency mismatch for order {}. Expected {} {}, received {} {}. Marking NEEDS_REVIEW.",
                        orderId, expectedPaise, payment.getCurrency(), payloadAmount, payloadCurrency);
                payment.setStatus(PaymentStatus.NEEDS_REVIEW);
                paymentRepository.save(payment);
                return; // Do NOT confirm booking on mismatch
            }

            // Payment arrived after booking was expired/cancelled: automatic refund
            if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
                if (paymentId != null && payment.getStatus() != PaymentStatus.REFUNDED) {
                    try {
                        razorpayService.refundPayment(paymentId, payment.getAmount());
                        payment.setRazorpayPaymentId(paymentId);
                        payment.setRazorpaySignature(signature);
                        payment.markRefunded();
                        paymentRepository.save(payment);
                        log.warn("Late webhook payment {} for {} booking {}. Automatic refund processed.",
                                paymentId, booking.getStatus(), booking.getId());
                    } catch (RazorpayException e) {
                        payment.setStatus(PaymentStatus.REFUND_FAILED);
                        paymentRepository.save(payment);
                        log.error("Automatic refund failed via webhook for order {}: {}", orderId, e.getMessage());
                    }
                }
                return;
            }

            if (booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
                payment.markSuccess(paymentId != null ? paymentId : "webhook_confirmed", signature);
                booking.confirm();
                paymentRepository.save(payment);
                bookingRepository.save(booking);
                log.info("Booking {} confirmed via webhook event '{}'", booking.getId(), event);
            }
        } else if ("payment.failed".equals(event)) {
            payment.markFailed();
            paymentRepository.save(payment);
            log.info(
                    "Payment attempt failed recorded via webhook for order {}. Seats retained and order left open for retry until expiry.",
                    orderId);
        }
    }

    /**
     * Cancels booking. If booking was confirmed and paid, initiates Razorpay
     * refund.
     * If the refund call fails, does NOT cancel the booking or release seats; marks
     * REFUND_FAILED.
     */
    @Transactional(noRollbackFor = { IllegalStateException.class })
    public BookingResponse cancel(Long bookingId, Long customerId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (customerId != null
                && (booking.getCustomer() == null || !booking.getCustomer().getId().equals(customerId))) {
            throw new ResourceNotFoundException("Booking not found");
        }

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return BookingResponse.from(booking);
        }

        if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.REFUND_FAILED) {
            throw new IllegalStateException("Cannot cancel booking in status: " + booking.getStatus());
        }

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            Optional<Payment> paymentOpt = paymentRepository.findForUpdateByBookingId(bookingId);
            if (paymentOpt.isPresent()) {
                Payment payment = paymentOpt.get();
                if (payment.getStatus() == PaymentStatus.SUCCESS && payment.getRazorpayPaymentId() != null) {
                    try {
                        razorpayService.refundPayment(payment.getRazorpayPaymentId(), payment.getAmount());
                        payment.markRefunded();
                        paymentRepository.save(payment);
                        log.info("Refund successful for booking {} and payment {}", bookingId,
                                payment.getRazorpayPaymentId());
                    } catch (RazorpayException e) {
                        payment.setStatus(PaymentStatus.REFUND_FAILED);
                        paymentRepository.save(payment);
                        booking.setStatus(BookingStatus.REFUND_FAILED);
                        bookingRepository.save(booking);
                        log.error("Refund failed for booking {}: {}. Booking marked REFUND_FAILED and seats retained.",
                                bookingId, e.getMessage());
                        throw new IllegalStateException("Refund failed: " + e.getMessage(), e);
                    }
                }
            }

            // Only release seats and cancel if refund succeeded (or unpaid)
            releaseSeatsInternal(booking);
            booking.cancel();
            bookingRepository.save(booking);
        } else if (booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
            releaseSeatsInternal(booking);
            booking.cancel();
            bookingRepository.save(booking);

            paymentRepository.findByBookingId(bookingId).ifPresent(p -> {
                if (p.getStatus() == PaymentStatus.CREATED) {
                    p.markFailed();
                    paymentRepository.save(p);
                }
            });
        }

        return BookingResponse.from(booking);
    }

    /**
     * Expire pending bookings older than 10 minutes, each in its own locked
     * transaction.
     */
    public void expirePendingBookings() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(10);
        List<Long> candidateIds = bookingRepository.findByStatusAndBookedAtBefore(BookingStatus.PENDING_PAYMENT, cutoff)
                .stream()
                .map(Booking::getId)
                .toList();

        for (Long bookingId : candidateIds) {
            try {
                bookingExpiryWorker.expireSingleBooking(bookingId, cutoff);
            } catch (Exception e) {
                log.error("Failed to expire booking {}: {}", bookingId, e.getMessage());
            }
        }
    }

    /**
     * Retries failed refunds under a payment row lock with an idempotency guard.
     * Before calling Razorpay, fetches the payment and skips refund if
     * amount_refunded already covers the amount.
     */
    @Transactional
    public int retryFailedRefunds() {
        List<Payment> failedPayments = paymentRepository.findByStatus(PaymentStatus.REFUND_FAILED);
        int successCount = 0;

        for (Payment p : failedPayments) {
            // Take the payment row lock
            Optional<Payment> lockedOpt = paymentRepository.findForUpdateById(p.getId());
            if (lockedOpt.isEmpty()) {
                continue;
            }
            Payment payment = lockedOpt.get();

            // Idempotency guard: never refund twice or if missing payment ID
            if (payment.getStatus() == PaymentStatus.REFUNDED || payment.getRazorpayPaymentId() == null) {
                continue;
            }

            try {
                // Fetch payment from Razorpay before initiating refund
                com.razorpay.Payment rzpPayment = razorpayService.fetchPayment(payment.getRazorpayPaymentId());
                long expectedPaise = payment.getAmount().multiply(HUNDRED)
                        .setScale(0, RoundingMode.UNNECESSARY)
                        .longValueExact();

                Number amtRefundedNum = (Number) rzpPayment.get("amount_refunded");
                long amountRefunded = amtRefundedNum != null ? amtRefundedNum.longValue() : 0L;

                // Skip the refund if amount_refunded already covers the amount
                if (amountRefunded >= expectedPaise) {
                    log.info("Payment {} was already refunded at gateway (amount_refunded: {}). Skipping gateway call.",
                            payment.getRazorpayPaymentId(), amountRefunded);
                    payment.markRefunded();
                    paymentRepository.save(payment);

                    Booking booking = payment.getBooking();
                    if (booking != null && booking.getStatus() == BookingStatus.REFUND_FAILED) {
                        booking.cancel();
                        bookingRepository.save(booking);
                    }
                    successCount++;
                    continue;
                }

                // If not already covered, call Razorpay refund
                razorpayService.refundPayment(payment.getRazorpayPaymentId(), payment.getAmount());
                payment.markRefunded();
                paymentRepository.save(payment);

                Booking booking = payment.getBooking();
                if (booking != null && booking.getStatus() == BookingStatus.REFUND_FAILED) {
                    booking.cancel();
                    bookingRepository.save(booking);
                }
                successCount++;
                log.info("Successfully retried refund for payment {} and booking {}", payment.getRazorpayPaymentId(),
                        booking != null ? booking.getId() : "null");
            } catch (RazorpayException e) {
                log.error("Refund retry failed again for payment {}: {}", payment.getRazorpayPaymentId(),
                        e.getMessage());
            }
        }
        return successCount;
    }

    @Transactional(readOnly = true)
    public BookingResponse find(Long bookingId, Customer currentUser) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        boolean isOwner = currentUser != null && booking.getCustomer() != null
                && booking.getCustomer().getId().equals(currentUser.getId());
        boolean isAdmin = currentUser != null && currentUser.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        if (!isOwner && !isAdmin) {
            throw new ResourceNotFoundException("Booking not found");
        }
        return BookingResponse.from(booking);
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> findByProfileId(Long profileId) {
        if (!customerRepository.existsById(profileId)) {
            throw new ResourceNotFoundException("Profile not found");
        }
        return bookingRepository.findByCustomerIdOrderByBookedAtDesc(profileId)
                .stream()
                .map(BookingResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> findByProfileId(Long profileId, int page, int size) {
        if (!customerRepository.existsById(profileId)) {
            throw new ResourceNotFoundException("Profile not found");
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        return bookingRepository.findByCustomerIdOrderByBookedAtDesc(profileId, PageRequest.of(safePage, safeSize))
                .map(BookingResponse::from);
    }

    private List<String> normalizeSeats(List<String> seatLabels) {
        List<String> labels = seatLabels.stream()
                .map(label -> label.trim().toUpperCase(Locale.ROOT))
                .sorted()
                .toList();

        if (labels.stream().distinct().count() != labels.size()) {
            throw new SeatUnavailableException("Duplicate seats not allowed");
        }
        return labels;
    }

    private void reserveSeatsInternal(Show show, List<String> labels) {
        List<ShowSeat> existing = showSeatRepository.findForUpdate(show.getId(), labels);
        if (existing.size() != labels.size() || existing.stream().anyMatch(ShowSeat::isReserved)) {
            throw new SeatUnavailableException("Seats are unavailable");
        }

        existing.forEach(ShowSeat::reserve);
        show.reserve(labels.size());
    }

    private void releaseSeatsInternal(Booking booking) {
        List<String> sortedLabels = booking.getSeatLabels().stream()
                .map(label -> label.trim().toUpperCase(Locale.ROOT))
                .sorted()
                .toList();
        List<ShowSeat> seats = showSeatRepository.findForUpdate(booking.getShow().getId(), sortedLabels);
        seats.forEach(ShowSeat::release);
        booking.getShow().release(booking.getSeatLabels().size());
        seatWaitlistService.notifyWaitlistForShow(
                booking.getShow().getId(),
                booking.getShow().getAvailableSeats());
    }

    private BigDecimal calculateAmount(Show show, int seatCount) {
        return show.getTicketPrice().multiply(BigDecimal.valueOf(seatCount));
    }
}
