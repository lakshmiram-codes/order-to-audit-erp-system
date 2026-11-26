package com.factory.orderaudit.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductPackSizeRepository extends JpaRepository<ProductPackSize, Long> {
    List<ProductPackSize> findByProductIdAndActiveTrue(Long productId);
}
