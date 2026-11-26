package com.factory.orderaudit.production;

import com.factory.orderaudit.bom.BillOfMaterials;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "production_runs")
@Getter
@Setter
@NoArgsConstructor
public class ProductionRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_number", nullable = false, unique = true, length = 50)
    private String runNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bom_id", nullable = false)
    private BillOfMaterials bom;

    @Column(name = "bom_version_number")
    private Integer bomVersionNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pack_size_id")
    private ProductPackSize packSize;

    @Column(name = "batch_size", nullable = false, precision = 12, scale = 4)
    private BigDecimal batchSize;

    @Column(name = "production_date", nullable = false)
    private LocalDate productionDate;

    @Column(name = "planned_start_at")
    private OffsetDateTime plannedStartAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "expected_output_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal expectedOutputQty;

    @Column(name = "expected_output_unit_code", length = 20)
    private String expectedOutputUnitCode;

    @Column(name = "actual_good_output", precision = 14, scale = 4)
    private BigDecimal actualGoodOutput;

    @Column(name = "damaged_output_qty", precision = 14, scale = 4)
    private BigDecimal damagedOutputQty = BigDecimal.ZERO;

    @Column(name = "raw_material_wastage_qty", precision = 14, scale = 4)
    private BigDecimal rawMaterialWastageQty = BigDecimal.ZERO;

    @Column(name = "damaged_packaging_qty", precision = 14, scale = 4)
    private BigDecimal damagedPackagingQty = BigDecimal.ZERO;

    @Column(name = "cartons_used", precision = 14, scale = 4)
    private BigDecimal cartonsUsed = BigDecimal.ZERO;

    @Column(name = "yield_variance_pct", precision = 8, scale = 2)
    private BigDecimal yieldVariancePct;

    @Column(name = "yield_alert", nullable = false)
    private boolean yieldAlert = false;

    @Column(name = "consumption_alert", nullable = false)
    private boolean consumptionAlert = false;

    @Column(name = "actuals_recorded", nullable = false)
    private boolean actualsRecorded = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ProductionRunStatus status = ProductionRunStatus.CREATED;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supervisor_id", nullable = false)
    private User supervisor;

    @Column(name = "posted_at")
    private OffsetDateTime postedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "posted_by")
    private User postedBy;

    @Column(length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    @OneToMany(mappedBy = "productionRun", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MaterialIssue> materialIssues = new ArrayList<>();

    @OneToMany(mappedBy = "productionRun", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ProductionOutput> outputs = new ArrayList<>();

    @OneToMany(mappedBy = "productionRun", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ProductionExpense> expenses = new ArrayList<>();
}
