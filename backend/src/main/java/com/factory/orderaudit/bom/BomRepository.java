package com.factory.orderaudit.bom;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BomRepository extends JpaRepository<BillOfMaterials, Long> {

    @Query("""
            SELECT DISTINCT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            ORDER BY p.name ASC, b.versionNumber DESC
            """)
    List<BillOfMaterials> findAllDetailed();

    @Query("""
            SELECT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            WHERE b.id = :id
            """)
    Optional<BillOfMaterials> findDetailedById(@Param("id") Long id);

    Optional<BillOfMaterials> findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(Long productId);

    @Query("SELECT COALESCE(MAX(b.versionNumber), 0) FROM BillOfMaterials b WHERE b.product.id = :productId")
    int findMaxVersionByProductId(@Param("productId") Long productId);
}
