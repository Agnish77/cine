package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.Theatre;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TheatreRepository extends JpaRepository<Theatre, Long> {
    List<Theatre> findByCity(String city);
    List<Theatre> findByCityIgnoreCaseOrderByName(String city);
    Optional<Theatre> findByNameAndCity(String name, String city);
}