package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.BookingResponse;
import com.cfs.BookMyShowBE.dto.CreateBookingRequest;
import com.cfs.BookMyShowBE.dto.PaymentOrderResponse;
import com.cfs.BookMyShowBE.dto.PaymentVerificationRequest;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final BookingService bookingService;

    public PaymentController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    /**
     * Create Razorpay order for a booking. Uses ONLY the authenticated customer from JWT.
     */
    @PostMapping("/create-order")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentOrderResponse createOrder(
            @RequestParam Long showId,
            @Valid @RequestBody CreateBookingRequest request,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required to create a payment order");
        }
        return bookingService.createBookingWithPayment(showId, request.seatLabels(), currentUser);
    }

    /**
     * Resume payment for an existing PENDING_PAYMENT booking owned by the authenticated customer.
     */
    @PostMapping("/resume/{bookingId}")
    public PaymentOrderResponse resumePayment(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required to resume payment");
        }
        return bookingService.resumePayment(bookingId, currentUser);
    }

    /**
     * Verify payment signature and confirm booking idempotently.
     */
    @PostMapping("/verify")
    public BookingResponse verify(
            @Valid @RequestBody PaymentVerificationRequest request,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required to verify payment");
        }
        return bookingService.verifyAndConfirmPayment(request, currentUser);
    }

    /**
     * Razorpay Webhook endpoint. Accepts raw request body and verifies X-Razorpay-Signature.
     */
    @PostMapping("/webhook")
    public ResponseEntity<Void> handleWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        bookingService.processWebhook(rawPayload, signature);
        return ResponseEntity.ok().build();
    }

    /**
     * Admin/Retry endpoint to retry REFUND_FAILED transactions idempotently.
     */
    @PostMapping("/refunds/retry")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<java.util.Map<String, Object>> retryFailedRefunds() {
        int count = bookingService.retryFailedRefunds();
        return ResponseEntity.ok(java.util.Map.of("retriedCount", count, "status", "SUCCESS"));
    }
}

