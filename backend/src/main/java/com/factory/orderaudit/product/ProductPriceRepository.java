package com.factory.orderaudit.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductPriceRepository extends JpaRepository<ProductPrice, Long> {
    List<ProductPrice> findByProductIdAndActiveTrueOrderByEffectiveFromDesc(Long productId);
    List<ProductPrice> findByProductIdOrderByEffectiveFromDescIdDesc(Long productId);
}
