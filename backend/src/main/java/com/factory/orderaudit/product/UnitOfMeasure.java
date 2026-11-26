package com.factory.orderaudit.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "units_of_measure")
@Getter
@Setter
@NoArgsConstructor
public class UnitOfMeasure {

    @Id
    @Column(length = 20)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false, length = 30)
    private String category;

    @Column(name = "base_unit_code", nullable = false, length = 20)
    private String baseUnitCode;

    @Column(name = "conversion_to_base", nullable = false, precision = 18, scale = 6)
    private BigDecimal conversionToBase;
}
