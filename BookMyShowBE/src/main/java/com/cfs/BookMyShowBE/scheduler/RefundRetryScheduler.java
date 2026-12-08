package com.cfs.BookMyShowBE.scheduler;

import com.cfs.BookMyShowBE.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RefundRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(RefundRetryScheduler.class);

    private final BookingService bookingService;

    public RefundRetryScheduler(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    /**
     * Periodically retries failed refunds every 5 minutes.
     */
    @Scheduled(fixedRate = 300000)
    public void sweepFailedRefunds() {
        log.debug("Running scheduled retry for REFUND_FAILED transactions...");
        int count = bookingService.retryFailedRefunds();
        if (count > 0) {
            log.info("Scheduled refund retry succeeded for {} transaction(s)", count);
        }
    }
}

