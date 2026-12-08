package com.cfs.BookMyShowBE.dto;

import com.cfs.BookMyShowBE.entity.SeatWaitlist;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.WaitlistStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WaitlistEntryResponse(
        Long id,
        Long showId,
        String movieTitle,
        Long movieId,
        String theatreName,
        String city,
        LocalDateTime startsAt,
        BigDecimal ticketPrice,
        int availableSeats,
        int desiredSeats,
        WaitlistStatus status,
        LocalDateTime createdAt,
        LocalDateTime notifiedAt
) {
    public static WaitlistEntryResponse from(SeatWaitlist entry) {
        Show show = entry.getShow();
        return new WaitlistEntryResponse(
                entry.getId(),
                show.getId(),
                show.getMovie() != null ? show.getMovie().getTitle() : null,
                show.getMovie() != null ? show.getMovie().getId() : null,
                show.getTheatre() != null ? show.getTheatre().getName() : null,
                show.getTheatre() != null ? show.getTheatre().getCity() : null,
                show.getStartsAt(),
                show.getTicketPrice(),
                show.getAvailableSeats(),
                entry.getDesiredSeats(),
                entry.getStatus(),
                entry.getCreatedAt(),
                entry.getNotifiedAt()
        );
    }
}
