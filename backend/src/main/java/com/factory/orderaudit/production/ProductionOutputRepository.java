package com.factory.orderaudit.production;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductionOutputRepository extends JpaRepository<ProductionOutput, Long> {

    @Query("""
            SELECT po FROM ProductionOutput po
            JOIN FETCH po.recordedBy u
            LEFT JOIN FETCH po.product p
            LEFT JOIN FETCH po.packSize ps
            WHERE po.productionRun.id = :runId
            ORDER BY po.recordedAt ASC, po.id ASC
            """)
    List<ProductionOutput> findByProductionRunIdOrderByRecordedAtAscIdAsc(@Param("runId") Long runId);
}
