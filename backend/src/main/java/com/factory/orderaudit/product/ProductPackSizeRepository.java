package com.factory.orderaudit.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductPackSizeRepository extends JpaRepository<ProductPackSize, Long> {
    List<ProductPackSize> findByProductIdAndActiveTrue(Long productId);
    List<ProductPackSize> findByProductIdOrderByNetWeightGramsAscIdAsc(Long productId);
    Optional<ProductPackSize> findByProductIdAndPackLabelIgnoreCase(Long productId, String packLabel);
}
