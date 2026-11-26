package com.factory.orderaudit.customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    Optional<Customer> findByCode(String code);
    Optional<Customer> findByCodeIgnoreCase(String code);
    List<Customer> findByAssignedSalesmanIdOrderByNameAsc(Long salesmanId);
    List<Customer> findAllByOrderByNameAsc();
}
