package com.factory.orderaudit.product;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class ProductDtos {

    public record ProductPackSizeDto(
            Long id,
            Long productId,
            String packLabel,
            BigDecimal netWeightGrams,
            int packetsPerCarton,
            BigDecimal sellingPrice,
            BigDecimal availableStock,
            boolean active
    ) {}

    public record CreatePackSizeRequest(
            @NotBlank String packLabel,
            @NotNull @DecimalMin("0.01") BigDecimal netWeightGrams,
            @Min(1) Integer packetsPerCarton,
            @NotNull @DecimalMin("0.01") BigDecimal sellingPrice
    ) {}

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
            boolean active,
            List<ProductPackSizeDto> packSizes
    ) {
        public static ProductDto from(Product p, BigDecimal availableStock) {
            return from(p, availableStock, List.of());
        }

        public static ProductDto from(Product p, BigDecimal availableStock, List<ProductPackSizeDto> packSizes) {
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
                    p.isActive(),
                    packSizes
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
