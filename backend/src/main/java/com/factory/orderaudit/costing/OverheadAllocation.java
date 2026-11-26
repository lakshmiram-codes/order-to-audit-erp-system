package com.factory.orderaudit.costing;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "overhead_allocations")
@Getter
@Setter
@NoArgsConstructor
public class OverheadAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "costing_record_id", nullable = false)
    private CostingRecord costingRecord;

    @Column(name = "expense_category", nullable = false, length = 40)
    private String expenseCategory;

    @Column(name = "allocated_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal allocatedAmount;

    @Column(nullable = false, length = 255)
    private String basis;
}
