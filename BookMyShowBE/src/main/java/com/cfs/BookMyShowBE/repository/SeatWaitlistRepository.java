package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.SeatWaitlist;
import com.cfs.BookMyShowBE.entity.WaitlistStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SeatWaitlistRepository extends JpaRepository<SeatWaitlist, Long> {

    Optional<SeatWaitlist> findByShowIdAndCustomerId(Long showId, Long customerId);

    @Query("SELECT w FROM SeatWaitlist w " +
           "JOIN FETCH w.show s " +
           "JOIN FETCH s.movie m " +
           "JOIN FETCH s.theatre t " +
           "WHERE w.customer.id = :customerId " +
           "AND w.status IN :statuses " +
           "ORDER BY w.createdAt DESC")
    List<SeatWaitlist> findByCustomerIdAndStatusInOrderByCreatedAtDesc(
            @Param("customerId") Long customerId,
            @Param("statuses") Collection<WaitlistStatus> statuses);

    List<SeatWaitlist> findByShowIdAndStatusAndDesiredSeatsLessThanEqualOrderByCreatedAtAsc(
            Long showId,
            WaitlistStatus status,
            int availableSeats);
}
