package com.factory.orderaudit.production;

import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "production_outputs")
@Getter
@Setter
@NoArgsConstructor
public class ProductionOutput {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "production_run_id", nullable = false)
    private ProductionRun productionRun;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pack_size_id")
    private ProductPackSize packSize;

    @Column(name = "unit_code", length = 20)
    private String unitCode;

    @Column(name = "good_output_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal goodOutputQty;

    @Column(name = "damaged_output_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal damagedOutputQty = BigDecimal.ZERO;

    @Column(name = "raw_wastage_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal rawWastageQty = BigDecimal.ZERO;

    @Column(name = "damaged_pouches_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal damagedPouchesQty = BigDecimal.ZERO;

    @Column(name = "cartons_used_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal cartonsUsedQty = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recorded_by", nullable = false)
    private User recordedBy;

    @Column(name = "recorded_at", nullable = false)
    private OffsetDateTime recordedAt = OffsetDateTime.now();

    @Column(length = 500)
    private String remarks;
}
