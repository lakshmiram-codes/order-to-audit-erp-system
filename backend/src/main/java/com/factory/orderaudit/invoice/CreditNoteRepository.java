package com.factory.orderaudit.invoice;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface CreditNoteRepository extends JpaRepository<CreditNote, Long> {
    long countByInvoiceId(Long invoiceId);

    List<CreditNote> findByInvoiceIdOrderByCreditDateDescIdDesc(Long invoiceId);

    @Query("""
            SELECT cn FROM CreditNote cn
            JOIN FETCH cn.invoice inv
            JOIN FETCH inv.customer c
            WHERE cn.creditDate >= :fromDate
              AND cn.creditDate <= :toDate
            ORDER BY cn.creditDate DESC, cn.id DESC
            """)
    List<CreditNote> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<CreditNote> search(LocalDate fromDate, LocalDate toDate) {
        return findBetweenDates(
                fromDate != null ? fromDate : LocalDate.of(1900, 1, 1),
                toDate != null ? toDate : LocalDate.of(2999, 12, 31)
        );
    }
}
