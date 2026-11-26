package com.factory.orderaudit.production;

import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "material_issues")
@Getter
@Setter
@NoArgsConstructor
public class MaterialIssue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "production_run_id", nullable = false)
    private ProductionRun productionRun;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_item_id", nullable = false)
    private InventoryItem inventoryItem;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_role", nullable = false, length = 30)
    private InventoryItemType itemRole;

    @Column(name = "planned_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal plannedQty;

    @Column(name = "issued_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal issuedQty = BigDecimal.ZERO;

    @Column(name = "wastage_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal wastageQty = BigDecimal.ZERO;

    @Column(name = "unit_code", nullable = false, length = 20)
    private String unitCode;

    @Column(name = "variance_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal varianceQty = BigDecimal.ZERO;

    @Column(name = "variance_pct", nullable = false, precision = 8, scale = 2)
    private BigDecimal variancePct = BigDecimal.ZERO;

    @Column(name = "variance_flagged", nullable = false)
    private boolean varianceFlagged = false;

    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost = BigDecimal.ZERO;

    @Column(name = "total_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean confirmed = false;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;
}
