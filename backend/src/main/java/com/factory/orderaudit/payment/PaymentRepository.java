package com.factory.orderaudit.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findWithLockById(@Param("id") Long id);

    @Query("""
            SELECT DISTINCT p FROM Payment p
            JOIN FETCH p.customer c
            LEFT JOIN FETCH p.recordedBy rb
            LEFT JOIN FETCH p.reversedBy revb
            LEFT JOIN FETCH p.allocations a
            LEFT JOIN FETCH a.invoice inv
            WHERE p.paymentDate >= :fromDate
              AND p.paymentDate <= :toDate
            ORDER BY p.paymentDate DESC, p.id DESC
            """)
    List<Payment> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    @Query("""
            SELECT DISTINCT p FROM Payment p
            JOIN FETCH p.customer c
            LEFT JOIN FETCH p.allocations a
            LEFT JOIN FETCH a.invoice inv
            WHERE p.status = com.factory.orderaudit.payment.PaymentStatus.RECORDED
              AND p.paymentDate <= :asOfDate
            ORDER BY p.paymentDate ASC, p.id ASC
            """)
    List<Payment> findActiveOnOrBefore(@Param("asOfDate") LocalDate asOfDate);

    @Query("""
            SELECT COALESCE(SUM(pa.allocatedAmount), 0)
            FROM PaymentAllocation pa
            WHERE pa.invoice.id = :invoiceId
              AND pa.reversed = false
              AND pa.payment.status = com.factory.orderaudit.payment.PaymentStatus.RECORDED
            """)
    BigDecimal sumActiveAllocatedForInvoice(@Param("invoiceId") Long invoiceId);

    default List<Payment> search(Long customerId, LocalDate fromDate, LocalDate toDate) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        return findBetweenDates(from, to).stream()
                .filter(p -> customerId == null || p.getCustomer().getId().equals(customerId))
                .toList();
    }
}
