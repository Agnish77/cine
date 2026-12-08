package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.Show;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ShowRepository extends JpaRepository<Show, Long> {
    boolean existsByMovieIdAndTheatreIdAndStartsAt(Long movieId, Long theatreId, LocalDateTime startsAt);

    @Query("select s from Show s join fetch s.movie m join fetch s.theatre t " +
            "where s.active = true and m.active = true and lower(t.city) = lower(:city) " +
            "and s.startsAt >= :from and s.startsAt < :to order by s.startsAt")
    List<Show> findActiveShows(@Param("city") String city, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select s from Show s join fetch s.movie m join fetch s.theatre t where s.id = :id")
    java.util.Optional<Show> findShowWithDetails(@Param("id") Long id);

    @Query("select distinct m from Show s join s.movie m join s.theatre t " +
            "where s.active = true and m.active = true and lower(t.city) = lower(:city) order by m.title")
    List<com.cfs.BookMyShowBE.entity.Movie> findActiveMoviesByCity(@Param("city") String city);
}