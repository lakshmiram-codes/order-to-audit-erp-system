package com.factory.orderaudit.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Query("""
            SELECT DISTINCT p FROM Payment p
            JOIN FETCH p.customer c
            LEFT JOIN FETCH p.allocations a
            LEFT JOIN FETCH a.invoice inv
            WHERE p.paymentDate >= :fromDate
              AND p.paymentDate <= :toDate
            ORDER BY p.paymentDate DESC, p.id DESC
            """)
    List<Payment> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<Payment> search(Long customerId, LocalDate fromDate, LocalDate toDate) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        return findBetweenDates(from, to).stream()
                .filter(p -> customerId == null || p.getCustomer().getId().equals(customerId))
                .toList();
    }
}
