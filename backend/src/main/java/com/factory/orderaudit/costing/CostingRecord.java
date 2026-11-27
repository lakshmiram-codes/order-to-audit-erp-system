package com.factory.orderaudit.costing;

import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "costing_records")
@Getter
@Setter
@NoArgsConstructor
public class CostingRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "production_run_id", nullable = false, unique = true)
    private ProductionRun productionRun;

    @Column(name = "raw_material_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal rawMaterialCost;

    @Column(name = "packaging_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal packagingCost;

    @Column(name = "labour_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal labourCost = BigDecimal.ZERO;

    @Column(name = "gas_power_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal gasPowerCost = BigDecimal.ZERO;

    @Column(name = "other_overhead_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal otherOverheadCost = BigDecimal.ZERO;

    @Column(name = "total_production_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalProductionCost;

    @Column(name = "good_output_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal goodOutputQty;

    @Column(name = "cost_per_packet", nullable = false, precision = 14, scale = 4)
    private BigDecimal costPerPacket;

    @Column(name = "selling_price_per_packet", nullable = false, precision = 14, scale = 2)
    private BigDecimal sellingPricePerPacket;

    @Column(name = "estimated_margin_per_packet", nullable = false, precision = 14, scale = 4)
    private BigDecimal estimatedMarginPerPacket;

    @Column(name = "estimated_margin_pct", nullable = false, precision = 8, scale = 2)
    private BigDecimal estimatedMarginPct;

    @Column(name = "valuation_method", nullable = false, length = 60)
    private String valuationMethod;

    @Column(name = "allocation_rule", nullable = false, length = 255)
    private String allocationRule;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CostingStatus status = CostingStatus.PROVISIONAL;

    @Column(name = "planned_production_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal plannedProductionCost = BigDecimal.ZERO;

    @Column(name = "cost_variance_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal costVarianceAmount = BigDecimal.ZERO;

    @Column(name = "cost_variance_pct", nullable = false, precision = 8, scale = 2)
    private BigDecimal costVariancePct = BigDecimal.ZERO;

    @Column(name = "calculated_at", nullable = false)
    private OffsetDateTime calculatedAt = OffsetDateTime.now();

    @Column(name = "finalized_at")
    private OffsetDateTime finalizedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finalized_by")
    private User finalizedBy;

    @OneToMany(mappedBy = "costingRecord", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OverheadAllocation> overheadAllocations = new ArrayList<>();
}
