package com.cfs.BookMyShowBE.scheduler;

import com.cfs.BookMyShowBE.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BookingExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryScheduler.class);

    private final BookingService bookingService;

    public BookingExpiryScheduler(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    /**
     * Periodically scan and expire PENDING_PAYMENT bookings older than 10 minutes.
     * Runs every 60 seconds.
     */
    @Scheduled(fixedRate = 60000)
    public void sweepExpiredBookings() {
        log.debug("Running periodic check for expired pending bookings...");
        bookingService.expirePendingBookings();
    }
}

