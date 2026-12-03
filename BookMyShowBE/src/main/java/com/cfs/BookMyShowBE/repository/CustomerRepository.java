package com.cfs.BookMyShowBE.repository;

import com.cfs.BookMyShowBE.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, Long> {
    boolean existsByEmail(String email);
    Optional<Customer> findByEmail(String email);
    boolean existsByPhone(String phone);
    Optional<Customer> findByPhone(String phone);
}