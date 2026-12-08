package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import com.cfs.BookMyShowBE.entity.PaymentStatus;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.repository.BookingRepository;
import com.cfs.BookMyShowBE.repository.PaymentRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class BookingExpiryWorker {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryWorker.class);

    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final ShowSeatRepository showSeatRepository;
    private final SeatWaitlistService seatWaitlistService;

    public BookingExpiryWorker(BookingRepository bookingRepository,
                               PaymentRepository paymentRepository,
                               ShowSeatRepository showSeatRepository,
                               SeatWaitlistService seatWaitlistService) {
        this.bookingRepository = bookingRepository;
        this.paymentRepository = paymentRepository;
        this.showSeatRepository = showSeatRepository;
        this.seatWaitlistService = seatWaitlistService;
    }

    /**
     * Expires a single booking in its own transaction using canonical lock order:
     * Booking -> Payment -> ShowSeat (sorted by seatLabel).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireSingleBooking(Long bookingId, LocalDateTime cutoff) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null
                || booking.getStatus() != BookingStatus.PENDING_PAYMENT
                || booking.getBookedAt() == null
                || !booking.getBookedAt().isBefore(cutoff)) {
            return false;
        }

        paymentRepository.findForUpdateByBookingId(booking.getId()).ifPresent(payment -> {
            if (payment.getStatus() == PaymentStatus.CREATED) {
                payment.markFailed();
                paymentRepository.save(payment);
            }
        });

        List<String> sortedLabels = booking.getSeatLabels().stream()
                .map(label -> label.trim().toUpperCase(Locale.ROOT))
                .sorted()
                .toList();
        List<ShowSeat> seats = showSeatRepository.findForUpdate(booking.getShow().getId(), sortedLabels);
        seats.forEach(ShowSeat::release);
        booking.getShow().release(booking.getSeatLabels().size());

        booking.expire();
        bookingRepository.save(booking);

        seatWaitlistService.notifyWaitlistForShow(
                booking.getShow().getId(),
                booking.getShow().getAvailableSeats());

        log.info("Expired booking {} due to payment timeout (10 min). Seats released.", booking.getId());
        return true;
    }
}
