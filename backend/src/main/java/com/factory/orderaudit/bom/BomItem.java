package com.factory.orderaudit.bom;

import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "bom_items")
@Getter
@Setter
@NoArgsConstructor
public class BomItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bom_id", nullable = false)
    private BillOfMaterials bom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_item_id", nullable = false)
    private InventoryItem inventoryItem;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_role", nullable = false, length = 30)
    private InventoryItemType itemRole;

    @Column(name = "standard_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal standardQty;

    @Column(name = "base_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal baseQty;

    @Column(name = "unit_code", nullable = false, length = 20)
    private String unitCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "packaging_rule", nullable = false, length = 30)
    private PackagingRule packagingRule = PackagingRule.BOM_PROPORTIONAL;

    @Column(length = 255)
    private String remarks;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();
}
