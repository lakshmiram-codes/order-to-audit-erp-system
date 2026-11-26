package com.factory.orderaudit.customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CustomerPriceRepository extends JpaRepository<CustomerPrice, Long> {
    List<CustomerPrice> findByCustomerIdAndProductIdAndActiveTrueOrderByEffectiveFromDesc(Long customerId, Long productId);
    List<CustomerPrice> findByCustomerIdOrderByEffectiveFromDescIdDesc(Long customerId);
}
