package com.factory.orderaudit.product;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String sku;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 60)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", nullable = false, length = 30)
    private ProductType productType = ProductType.FINISHED_GOOD;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "reorder_level", nullable = false, precision = 14, scale = 4)
    private BigDecimal reorderLevel = new BigDecimal("20.0000");

    @Column(name = "hsn_code", nullable = false, length = 20)
    private String hsnCode;

    @Column(name = "gst_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal gstRate;

    @Column(name = "base_selling_price", nullable = false, precision = 14, scale = 2)
    private BigDecimal baseSellingPrice;

    @Column(name = "unit_code", nullable = false, length = 20)
    private String unitCode;

    @Column(name = "pack_weight_grams", precision = 12, scale = 3)
    private BigDecimal packWeightGrams;

    @Column(name = "packets_per_carton", nullable = false)
    private int packetsPerCarton = 20;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();
}
