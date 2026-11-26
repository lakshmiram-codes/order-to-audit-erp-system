package com.factory.orderaudit.product;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public class ProductDtos {

    public record ProductDto(
            Long id,
            String sku,
            String name,
            String category,
            String hsnCode,
            BigDecimal gstRate,
            BigDecimal baseSellingPrice,
            String unitCode,
            BigDecimal packWeightGrams,
            int packetsPerCarton,
            BigDecimal availableStock,
            boolean active
    ) {
        public static ProductDto from(Product p, BigDecimal availableStock) {
            return new ProductDto(
                    p.getId(),
                    p.getSku(),
                    p.getName(),
                    p.getCategory(),
                    p.getHsnCode(),
                    p.getGstRate(),
                    p.getBaseSellingPrice(),
                    p.getUnitCode(),
                    p.getPackWeightGrams(),
                    p.getPacketsPerCarton(),
                    availableStock,
                    p.isActive()
            );
        }
    }

    public record CreateProductRequest(
            @NotBlank String sku,
            @NotBlank String name,
            @NotBlank String category,
            @NotBlank String hsnCode,
            @NotNull @DecimalMin("0.00") BigDecimal gstRate,
            @NotNull @DecimalMin("0.01") BigDecimal baseSellingPrice,
            @NotBlank String unitCode,
            BigDecimal packWeightGrams,
            @Min(1) Integer packetsPerCarton
    ) {}

    public record UpdateProductRequest(
            @NotBlank String name,
            @NotBlank String category,
            @NotBlank String hsnCode,
            @NotNull @DecimalMin("0.00") BigDecimal gstRate,
            @NotNull @DecimalMin("0.01") BigDecimal baseSellingPrice,
            BigDecimal packWeightGrams,
            @Min(1) Integer packetsPerCarton,
            Boolean active
    ) {}

    public record ProductPriceRequest(
            @NotBlank String priceListName,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {}

    public record UnitDto(String code, String name, String category, String baseUnitCode, BigDecimal conversionToBase) {}
}
