package com.factory.orderaudit.sales;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    Optional<SalesOrder> findByIdempotencyKey(String idempotencyKey);

    Optional<SalesOrder> findBySalesmanIdAndIdempotencyKey(Long salesmanId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT so FROM SalesOrder so WHERE so.id = :id")
    Optional<SalesOrder> findWithLockById(@Param("id") Long id);

    @Query("""
            SELECT DISTINCT so FROM SalesOrder so
            JOIN FETCH so.customer c
            JOIN FETCH so.salesman s
            LEFT JOIN FETCH so.items i
            LEFT JOIN FETCH i.product p
            WHERE so.orderDate >= :fromDate
              AND so.orderDate <= :toDate
            ORDER BY so.orderDate DESC, so.id DESC
            """)
    List<SalesOrder> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<SalesOrder> search(Long salesmanId, OrderStatus status, LocalDate fromDate, LocalDate toDate) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        return findBetweenDates(from, to).stream()
                .filter(so -> salesmanId == null || so.getSalesman().getId().equals(salesmanId))
                .filter(so -> status == null || so.getStatus() == status)
                .toList();
    }

    @Query("""
            SELECT so FROM SalesOrder so
            JOIN FETCH so.customer c
            JOIN FETCH so.salesman s
            LEFT JOIN FETCH so.items i
            LEFT JOIN FETCH i.product p
            WHERE so.id = :id
            """)
    Optional<SalesOrder> findDetailedById(@Param("id") Long id);
}
