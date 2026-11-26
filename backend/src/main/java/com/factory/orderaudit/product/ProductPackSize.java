package com.factory.orderaudit.product;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "product_pack_sizes")
@Getter
@Setter
@NoArgsConstructor
public class ProductPackSize {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "pack_label", nullable = false, length = 60)
    private String packLabel;

    @Column(name = "net_weight_grams", nullable = false, precision = 12, scale = 3)
    private BigDecimal netWeightGrams;

    @Column(name = "unit_code", nullable = false, length = 20)
    private String unitCode = "packet";

    @Column(name = "packets_per_carton", nullable = false)
    private int packetsPerCarton = 20;

    @Column(name = "selling_price", nullable = false, precision = 14, scale = 2)
    private BigDecimal sellingPrice;

    @Column(nullable = false)
    private boolean active = true;
}
