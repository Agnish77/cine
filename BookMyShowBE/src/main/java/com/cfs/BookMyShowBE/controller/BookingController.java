package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.BookingResponse;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.service.BookingService;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping("/me")
    public ResponseEntity<List<BookingResponse>> getMyBookings(
            @AuthenticationPrincipal Customer currentUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (currentUser == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required to view bookings");
        }
        Page<BookingResponse> result = bookingService.findByProfileId(currentUser.getId(), page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(result.getTotalElements()))
                .body(result.getContent());
    }

    @PostMapping("/{bookingId}/cancel")
    public BookingResponse cancel(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required to cancel bookings");
        }
        return bookingService.cancel(bookingId, currentUser.getId());
    }

    @GetMapping("/{bookingId}")
    public BookingResponse find(
            @PathVariable Long bookingId,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authentication required to view booking");
        }
        return bookingService.find(bookingId, currentUser);
    }
}