package com.factory.orderaudit.purchase;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {

    @Query("""
            SELECT DISTINCT p FROM Purchase p
            JOIN FETCH p.supplier s
            LEFT JOIN FETCH p.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product
            LEFT JOIN FETCH p.createdBy
            LEFT JOIN FETCH p.receivedBy
            WHERE p.purchaseDate >= :fromDate
              AND p.purchaseDate <= :toDate
            ORDER BY p.purchaseDate DESC, p.id DESC
            """)
    List<Purchase> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<Purchase> search(LocalDate fromDate, LocalDate toDate) {
        return findBetweenDates(
                fromDate != null ? fromDate : LocalDate.of(1900, 1, 1),
                toDate != null ? toDate : LocalDate.of(2999, 12, 31)
        );
    }

    @Query("""
            SELECT p FROM Purchase p
            JOIN FETCH p.supplier
            LEFT JOIN FETCH p.items i
            LEFT JOIN FETCH i.inventoryItem ii
            LEFT JOIN FETCH ii.product
            LEFT JOIN FETCH p.createdBy
            LEFT JOIN FETCH p.receivedBy
            WHERE p.id = :id
            """)
    Optional<Purchase> findDetailedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Purchase p WHERE p.id = :id")
    Optional<Purchase> findWithLockById(@Param("id") Long id);

    boolean existsBySupplierIdAndSupplierInvoiceNoIgnoreCaseAndStatusNot(
            Long supplierId, String supplierInvoiceNo, PurchaseStatus excludedStatus);
}
