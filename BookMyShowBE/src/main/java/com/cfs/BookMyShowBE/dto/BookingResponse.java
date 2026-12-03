package com.cfs.BookMyShowBE.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;

public record BookingResponse(
        Long id,
        Long showId,
        Long profileId,
        String movieTitle,
        String theatreName,
        String theatreCity,
        String customerName,
        String customerEmail,
        String customerPhone,
        List<String> seatLabels,
        BigDecimal totalAmount,
        BookingStatus status,
        LocalDateTime bookedAt,
        String expiresAt,
        LocalDateTime showStartsAt
) {
    public BookingResponse(Long id, Long showId, Long profileId, String movieTitle, String theatreName,
                           String customerName, String customerEmail, String customerPhone,
                           List<String> seatLabels, BigDecimal totalAmount, BookingStatus status,
                           LocalDateTime bookedAt) {
        this(id, showId, profileId, movieTitle, theatreName, null, customerName, customerEmail, customerPhone,
                seatLabels, totalAmount, status, bookedAt,
                (status == BookingStatus.PENDING_PAYMENT && bookedAt != null)
                        ? bookedAt.plusMinutes(10).atZone(ZoneId.systemDefault()).toInstant().toString()
                        : null,
                null);
    }

    public static BookingResponse from(Booking booking) {
        String expiresAt = (booking.getStatus() == BookingStatus.PENDING_PAYMENT && booking.getBookedAt() != null)
                ? booking.getBookedAt().plusMinutes(10).atZone(ZoneId.systemDefault()).toInstant().toString()
                : null;
        return new BookingResponse(
                booking.getId(),
                booking.getShow() != null ? booking.getShow().getId() : null,
                booking.getCustomer() != null ? booking.getCustomer().getId() : null,
                (booking.getShow() != null && booking.getShow().getMovie() != null) ? booking.getShow().getMovie().getTitle() : null,
                (booking.getShow() != null && booking.getShow().getTheatre() != null) ? booking.getShow().getTheatre().getName() : null,
                (booking.getShow() != null && booking.getShow().getTheatre() != null) ? booking.getShow().getTheatre().getCity() : null,
                booking.getCustomerName(),
                booking.getCustomerEmail(),
                booking.getCustomerPhone(),
                booking.getSeatLabels() != null ? List.copyOf(booking.getSeatLabels()) : List.of(),
                booking.getTotalAmount(),
                booking.getStatus(),
                booking.getBookedAt(),
                expiresAt,
                booking.getShow() != null ? booking.getShow().getStartsAt() : null
        );
    }
}
