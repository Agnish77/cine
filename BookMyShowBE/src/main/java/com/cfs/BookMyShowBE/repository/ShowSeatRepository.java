package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.ShowSeat;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public interface ShowSeatRepository extends JpaRepository<ShowSeat, Long> {

    @Query("select s.seatLabel from ShowSeat s where s.show.id = :showId and s.reserved = false order by s.id")
    List<String> findAvailableSeats(@Param("showId") Long showId);

    @Query("select s.show.id, s.seatLabel from ShowSeat s where s.show.id in :showIds and s.reserved = false order by s.show.id, s.id")
    List<Object[]> findAvailableSeatsByShowIds(@Param("showIds") List<Long> showIds);

    default Map<Long, List<String>> findAvailableSeatsGroupedByShowId(List<Long> showIds) {
        if (showIds == null || showIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<String>> grouped = new LinkedHashMap<>();
        for (Object[] row : findAvailableSeatsByShowIds(showIds)) {
            Long showId = (Long) row[0];
            String seatLabel = (String) row[1];
            grouped.computeIfAbsent(showId, k -> new ArrayList<>()).add(seatLabel);
        }
        return grouped;
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShowSeat s where s.show.id = :showId and s.seatLabel in :labels order by s.seatLabel asc")
    List<ShowSeat> findForUpdate(@Param("showId") Long showId, @Param("labels") List<String> labels);

    java.util.Optional<ShowSeat> findByShowIdAndSeatLabel(Long showId, String seatLabel);

    List<ShowSeat> findByShowIdOrderByIdAsc(Long showId);
}