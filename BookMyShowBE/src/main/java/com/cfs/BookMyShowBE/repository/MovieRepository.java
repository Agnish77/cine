package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.Movie;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MovieRepository extends JpaRepository<Movie, Long> {
    List<Movie> findByActiveTrueOrderByTitle();
    Optional<Movie> findByTitle(String title);
    List<Movie> findByLanguage(String language);
    List<Movie> findByGenre(String genre);
}