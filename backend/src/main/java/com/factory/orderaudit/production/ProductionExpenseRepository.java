package com.factory.orderaudit.production;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductionExpenseRepository extends JpaRepository<ProductionExpense, Long> {
    List<ProductionExpense> findByProductionRunIdOrderByRecordedAtAsc(Long productionRunId);
}
