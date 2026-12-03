package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByCustomerPhoneOrderByBookedAtDesc(String customerPhone);
    Optional<Booking> findByIdAndCustomerPhone(Long id, String customerPhone);
    List<Booking> findByCustomerIdOrderByBookedAtDesc(Long customerId);
    Page<Booking> findByCustomerIdOrderByBookedAtDesc(Long customerId, Pageable pageable);
    Optional<Booking> findByIdAndCustomerId(Long id, Long customerId);

    List<Booking> findByStatusAndBookedAtBefore(BookingStatus status, LocalDateTime cutoffTime);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);
}
