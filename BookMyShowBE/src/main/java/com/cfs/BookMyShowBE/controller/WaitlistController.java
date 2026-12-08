package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.WaitlistEntryResponse;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.service.SeatWaitlistService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/waitlist")
public class WaitlistController {

    private final SeatWaitlistService waitlistService;

    public WaitlistController(SeatWaitlistService waitlistService) {
        this.waitlistService = waitlistService;
    }

    @PostMapping("/shows/{showId}")
    public ResponseEntity<WaitlistEntryResponse> joinWaitlist(
            @PathVariable Long showId,
            @RequestParam(defaultValue = "1") int desiredSeats,
            @AuthenticationPrincipal Customer currentUser) {
        requireAuth(currentUser);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(waitlistService.joinWaitlist(showId, desiredSeats, currentUser));
    }

    @GetMapping("/me")
    public List<WaitlistEntryResponse> getMyWaitlist(@AuthenticationPrincipal Customer currentUser) {
        requireAuth(currentUser);
        return waitlistService.getMyWaitlist(currentUser);
    }

    @PostMapping("/{waitlistId}/acknowledge")
    public WaitlistEntryResponse acknowledge(
            @PathVariable Long waitlistId,
            @AuthenticationPrincipal Customer currentUser) {
        requireAuth(currentUser);
        return waitlistService.acknowledge(waitlistId, currentUser);
    }

    @DeleteMapping("/{waitlistId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveWaitlist(
            @PathVariable Long waitlistId,
            @AuthenticationPrincipal Customer currentUser) {
        requireAuth(currentUser);
        waitlistService.leaveWaitlist(waitlistId, currentUser);
    }

    private void requireAuth(Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
    }
}
