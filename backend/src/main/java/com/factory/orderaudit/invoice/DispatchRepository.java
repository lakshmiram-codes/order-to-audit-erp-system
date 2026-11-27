package com.factory.orderaudit.invoice;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DispatchRepository extends JpaRepository<Dispatch, Long> {

    boolean existsByInvoiceId(Long invoiceId);

    boolean existsByInvoiceIdAndStatus(Long invoiceId, DispatchStatus status);

    Optional<Dispatch> findByInvoiceId(Long invoiceId);

    List<Dispatch> findByInvoiceIdOrderByDispatchDateDescIdDesc(Long invoiceId);

    List<Dispatch> findBySalesOrderIdOrderByDispatchDateDescIdDesc(Long salesOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Dispatch d WHERE d.id = :id")
    Optional<Dispatch> findWithLockById(@Param("id") Long id);

    @Query("""
            SELECT DISTINCT d FROM Dispatch d
            JOIN FETCH d.salesOrder so
            JOIN FETCH so.customer c
            JOIN FETCH so.salesman s
            JOIN FETCH d.invoice inv
            JOIN FETCH d.dispatchedBy db
            LEFT JOIN FETCH d.confirmedBy cb
            LEFT JOIN FETCH d.items i
            LEFT JOIN FETCH i.product p
            LEFT JOIN FETCH i.packSize ps
            LEFT JOIN FETCH i.salesOrderItem soi
            WHERE d.id = :id
            """)
    Optional<Dispatch> findDetailedById(@Param("id") Long id);

    @Query("""
            SELECT DISTINCT d FROM Dispatch d
            JOIN FETCH d.salesOrder so
            JOIN FETCH so.customer c
            JOIN FETCH so.salesman s
            JOIN FETCH d.invoice inv
            JOIN FETCH d.dispatchedBy db
            LEFT JOIN FETCH d.confirmedBy cb
            LEFT JOIN FETCH d.items i
            LEFT JOIN FETCH i.product p
            LEFT JOIN FETCH i.packSize ps
            LEFT JOIN FETCH i.salesOrderItem soi
            ORDER BY d.dispatchDate DESC, d.id DESC
            """)
    List<Dispatch> findAllDetailed();

    @Query("""
            SELECT DISTINCT d FROM Dispatch d
            JOIN FETCH d.items i
            JOIN FETCH i.salesOrderItem soi
            WHERE d.invoice.id = :invoiceId
            ORDER BY d.id ASC
            """)
    List<Dispatch> findDetailedByInvoiceId(@Param("invoiceId") Long invoiceId);
}
