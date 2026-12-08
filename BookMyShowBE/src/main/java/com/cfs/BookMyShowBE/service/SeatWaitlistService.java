package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.dto.WaitlistEntryResponse;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.SeatWaitlist;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.WaitlistStatus;
import com.cfs.BookMyShowBE.repository.SeatWaitlistRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class SeatWaitlistService {

    private static final Logger log = LoggerFactory.getLogger(SeatWaitlistService.class);
    private static final List<WaitlistStatus> ACTIVE_STATUSES = List.of(WaitlistStatus.WAITING, WaitlistStatus.NOTIFIED);

    private final SeatWaitlistRepository waitlistRepository;
    private final ShowRepository showRepository;

    public SeatWaitlistService(SeatWaitlistRepository waitlistRepository, ShowRepository showRepository) {
        this.waitlistRepository = waitlistRepository;
        this.showRepository = showRepository;
    }

    @Transactional
    public WaitlistEntryResponse joinWaitlist(Long showId, int desiredSeats, Customer currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new ResourceNotFoundException("Authenticated customer required");
        }
        if (desiredSeats < 1 || desiredSeats > 10) {
            throw new IllegalArgumentException("Desired seats must be between 1 and 10");
        }

        Show show = showRepository.findById(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show not found"));

        if (show.getStartsAt() != null && !show.getStartsAt().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException("Cannot join waitlist for a show that has already started");
        }

        if (show.getAvailableSeats() >= desiredSeats) {
            throw new IllegalStateException("Seats are already available for this show — you can book directly");
        }

        SeatWaitlist entry = waitlistRepository.findByShowIdAndCustomerId(showId, currentUser.getId())
                .map(existing -> {
                    existing.resetWaiting(desiredSeats);
                    return existing;
                })
                .orElseGet(() -> new SeatWaitlist(show, currentUser, desiredSeats));

        SeatWaitlist saved = waitlistRepository.save(entry);
        return WaitlistEntryResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<WaitlistEntryResponse> getMyWaitlist(Customer currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new ResourceNotFoundException("Authenticated customer required");
        }
        LocalDateTime now = LocalDateTime.now();
        return waitlistRepository
                .findByCustomerIdAndStatusInOrderByCreatedAtDesc(currentUser.getId(), ACTIVE_STATUSES)
                .stream()
                .filter(w -> w.getShow().getStartsAt() == null || w.getShow().getStartsAt().isAfter(now))
                .map(WaitlistEntryResponse::from)
                .toList();
    }

    @Transactional
    public WaitlistEntryResponse acknowledge(Long waitlistId, Customer currentUser) {
        SeatWaitlist entry = findOwnedEntry(waitlistId, currentUser);
        entry.setStatus(WaitlistStatus.ACKNOWLEDGED);
        return WaitlistEntryResponse.from(waitlistRepository.save(entry));
    }

    @Transactional
    public void leaveWaitlist(Long waitlistId, Customer currentUser) {
        SeatWaitlist entry = findOwnedEntry(waitlistId, currentUser);
        entry.setStatus(WaitlistStatus.CANCELLED);
        waitlistRepository.save(entry);
    }

    /**
     * Marks matching WAITING entries as NOTIFIED when seats are released back to a show.
     */
    @Transactional
    public int notifyWaitlistForShow(Long showId, int currentAvailableSeats) {
        if (showId == null || currentAvailableSeats <= 0) {
            return 0;
        }
        List<SeatWaitlist> matching = waitlistRepository
                .findByShowIdAndStatusAndDesiredSeatsLessThanEqualOrderByCreatedAtAsc(
                        showId, WaitlistStatus.WAITING, currentAvailableSeats);
        if (matching.isEmpty()) {
            return 0;
        }
        matching.forEach(SeatWaitlist::markNotified);
        waitlistRepository.saveAll(matching);
        log.info("Notified {} waitlist watcher(s) for show {} ({} seats now available)",
                matching.size(), showId, currentAvailableSeats);
        return matching.size();
    }

    private SeatWaitlist findOwnedEntry(Long waitlistId, Customer currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new ResourceNotFoundException("Authenticated customer required");
        }
        SeatWaitlist entry = waitlistRepository.findById(waitlistId)
                .orElseThrow(() -> new ResourceNotFoundException("Waitlist entry not found"));
        if (!entry.getCustomer().getId().equals(currentUser.getId())) {
            throw new ResourceNotFoundException("Waitlist entry not found");
        }
        return entry;
    }
}
