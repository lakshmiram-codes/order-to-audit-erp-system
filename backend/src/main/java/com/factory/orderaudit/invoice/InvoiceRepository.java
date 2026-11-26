package com.factory.orderaudit.invoice;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    Optional<Invoice> findBySalesOrderId(Long salesOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT inv FROM Invoice inv JOIN FETCH inv.customer c WHERE inv.id = :id")
    Optional<Invoice> findWithLockById(@Param("id") Long id);

    @Query("""
            SELECT DISTINCT inv FROM Invoice inv
            JOIN FETCH inv.customer c
            JOIN FETCH inv.salesOrder so
            LEFT JOIN FETCH inv.items i
            LEFT JOIN FETCH i.product p
            WHERE inv.invoiceDate >= :fromDate
              AND inv.invoiceDate <= :toDate
            ORDER BY inv.invoiceDate DESC, inv.id DESC
            """)
    List<Invoice> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<Invoice> search(Long customerId, LocalDate fromDate, LocalDate toDate) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        return findBetweenDates(from, to).stream()
                .filter(inv -> customerId == null || inv.getCustomer().getId().equals(customerId))
                .toList();
    }

    @Query("""
            SELECT inv FROM Invoice inv
            JOIN FETCH inv.customer c
            JOIN FETCH inv.salesOrder so
            LEFT JOIN FETCH inv.items i
            LEFT JOIN FETCH i.product p
            WHERE inv.id = :id
            """)
    Optional<Invoice> findDetailedById(@Param("id") Long id);
}
