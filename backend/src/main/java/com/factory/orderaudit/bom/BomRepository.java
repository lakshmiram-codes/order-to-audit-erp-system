package com.factory.orderaudit.bom;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BomRepository extends JpaRepository<BillOfMaterials, Long> {

    @Query("""
            SELECT DISTINCT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.packSize ps
            LEFT JOIN FETCH b.createdBy cb
            LEFT JOIN FETCH b.updatedBy ub
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product iip
            ORDER BY p.name ASC, b.versionNumber DESC
            """)
    List<BillOfMaterials> findAllDetailed();

    @Query("""
            SELECT DISTINCT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.packSize ps
            LEFT JOIN FETCH b.createdBy cb
            LEFT JOIN FETCH b.updatedBy ub
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product iip
            WHERE b.product.id = :productId
            ORDER BY b.versionNumber DESC
            """)
    List<BillOfMaterials> findByProductIdDetailed(@Param("productId") Long productId);

    @Query("""
            SELECT DISTINCT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.packSize ps
            LEFT JOIN FETCH b.createdBy cb
            LEFT JOIN FETCH b.updatedBy ub
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product iip
            WHERE b.product.id = :productId
              AND ((:packSizeId IS NULL AND b.packSize IS NULL) OR b.packSize.id = :packSizeId)
            ORDER BY b.versionNumber DESC
            """)
    List<BillOfMaterials> findVersionsByProductAndPack(
            @Param("productId") Long productId,
            @Param("packSizeId") Long packSizeId
    );

    @Query("""
            SELECT b FROM BillOfMaterials b
            JOIN FETCH b.product p
            LEFT JOIN FETCH b.packSize ps
            LEFT JOIN FETCH b.createdBy cb
            LEFT JOIN FETCH b.updatedBy ub
            LEFT JOIN FETCH b.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product iip
            WHERE b.id = :id
            """)
    Optional<BillOfMaterials> findDetailedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BillOfMaterials b WHERE b.id = :id")
    Optional<BillOfMaterials> findWithLockById(@Param("id") Long id);

    Optional<BillOfMaterials> findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(Long productId);

    @Query("""
            SELECT b FROM BillOfMaterials b
            WHERE b.product.id = :productId
              AND ((:packSizeId IS NULL AND b.packSize IS NULL) OR b.packSize.id = :packSizeId)
              AND b.status = com.factory.orderaudit.bom.BomStatus.ACTIVE
            ORDER BY b.versionNumber DESC
            """)
    List<BillOfMaterials> findActiveByProductAndPack(
            @Param("productId") Long productId,
            @Param("packSizeId") Long packSizeId
    );

    @Query("""
            SELECT COALESCE(MAX(b.versionNumber), 0) FROM BillOfMaterials b
            WHERE b.product.id = :productId
              AND ((:packSizeId IS NULL AND b.packSize IS NULL) OR b.packSize.id = :packSizeId)
            """)
    int findMaxVersionByProductAndPack(@Param("productId") Long productId, @Param("packSizeId") Long packSizeId);

    @Query("SELECT COALESCE(MAX(b.versionNumber), 0) FROM BillOfMaterials b WHERE UPPER(b.bomCode) = UPPER(:bomCode)")
    int findMaxVersionByBomCode(@Param("bomCode") String bomCode);

    boolean existsByBomCodeIgnoreCaseAndVersionNumber(String bomCode, int versionNumber);
}
