package com.factory.orderaudit.bom;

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
@Table(name = "bill_of_materials")
@Getter
@Setter
@NoArgsConstructor
public class BillOfMaterials {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "bom_code", nullable = false, length = 60)
    private String bomCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pack_size_id")
    private ProductPackSize packSize;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "batch_size", nullable = false, precision = 12, scale = 4)
    private BigDecimal batchSize = BigDecimal.ONE;

    @Column(name = "expected_output_qty", nullable = false, precision = 14, scale = 4)
    private BigDecimal expectedOutputQty;

    @Column(name = "output_unit_code", nullable = false, length = 20)
    private String outputUnitCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private BomStatus status = BomStatus.DRAFT;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "effective_until")
    private LocalDate effectiveUntil;

    @Column(nullable = false)
    private boolean active = false;

    @Column(length = 500)
    private String description;

    @Column(length = 500)
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    @OneToMany(mappedBy = "bom", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<BomItem> items = new ArrayList<>();

    public void applyStatus(BomStatus nextStatus) {
        this.status = nextStatus;
        this.active = (nextStatus == BomStatus.ACTIVE);
    }
}
