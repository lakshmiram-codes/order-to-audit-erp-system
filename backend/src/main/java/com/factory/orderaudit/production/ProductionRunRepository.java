package com.factory.orderaudit.production;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ProductionRunRepository extends JpaRepository<ProductionRun, Long> {

    @Query("""
            SELECT DISTINCT pr FROM ProductionRun pr
            JOIN FETCH pr.product p
            JOIN FETCH pr.bom b
            JOIN FETCH pr.supervisor s
            WHERE pr.productionDate >= :fromDate
              AND pr.productionDate <= :toDate
            ORDER BY pr.productionDate DESC, pr.id DESC
            """)
    List<ProductionRun> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<ProductionRun> search(LocalDate fromDate, LocalDate toDate) {
        return findBetweenDates(
                fromDate != null ? fromDate : LocalDate.of(1900, 1, 1),
                toDate != null ? toDate : LocalDate.of(2999, 12, 31)
        );
    }

    @Query("""
            SELECT pr FROM ProductionRun pr
            JOIN FETCH pr.product p
            JOIN FETCH pr.bom b
            JOIN FETCH pr.supervisor s
            LEFT JOIN FETCH pr.materialIssues mi
            LEFT JOIN FETCH mi.inventoryItem ii
            WHERE pr.id = :id
            """)
    Optional<ProductionRun> findDetailedById(@Param("id") Long id);
}
