package com.factory.orderaudit.costing;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CostingRecordRepository extends JpaRepository<CostingRecord, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cr FROM CostingRecord cr WHERE cr.productionRun.id = :runId")
    Optional<CostingRecord> findWithLockByProductionRunId(@Param("runId") Long runId);

    @Query("""
            SELECT cr FROM CostingRecord cr
            JOIN FETCH cr.productionRun pr
            JOIN FETCH pr.product p
            LEFT JOIN FETCH cr.finalizedBy fb
            LEFT JOIN FETCH cr.overheadAllocations
            WHERE pr.id = :runId
            """)
    Optional<CostingRecord> findByProductionRunId(@Param("runId") Long runId);

    @Query("""
            SELECT DISTINCT cr FROM CostingRecord cr
            JOIN FETCH cr.productionRun pr
            JOIN FETCH pr.product p
            LEFT JOIN FETCH cr.finalizedBy fb
            WHERE pr.productionDate >= :fromDate
              AND pr.productionDate <= :toDate
            ORDER BY pr.productionDate DESC, cr.id DESC
            """)
    List<CostingRecord> findBetweenDates(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    default List<CostingRecord> findAllDetailed(LocalDate fromDate, LocalDate toDate) {
        return findBetweenDates(
                fromDate != null ? fromDate : LocalDate.of(1900, 1, 1),
                toDate != null ? toDate : LocalDate.of(2999, 12, 31)
        );
    }
}
