package com.factory.orderaudit.product;

import jakarta.validation.constraints.DecimalMax;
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
            String unitCode,
            int packetsPerCarton,
            BigDecimal sellingPrice,
            BigDecimal availableStock,
            boolean active
    ) {}

    public record CreatePackSizeRequest(
            @NotBlank(message = "Pack label is required") String packLabel,
            @NotNull @DecimalMin(value = "0.01", message = "Net weight must be positive") BigDecimal netWeightGrams,
            String unitCode,
            @Min(1) Integer packetsPerCarton,
            @NotNull @DecimalMin(value = "0.00", message = "Selling price cannot be negative") BigDecimal sellingPrice
    ) {
        public CreatePackSizeRequest(String packLabel, BigDecimal netWeightGrams, Integer packetsPerCarton, BigDecimal sellingPrice) {
            this(packLabel, netWeightGrams, "packet", packetsPerCarton, sellingPrice);
        }
    }

    public record UpdatePackSizeRequest(
            @NotBlank(message = "Pack label is required") String packLabel,
            @NotNull @DecimalMin(value = "0.01", message = "Net weight must be positive") BigDecimal netWeightGrams,
            String unitCode,
            @Min(1) Integer packetsPerCarton,
            @NotNull @DecimalMin(value = "0.00", message = "Selling price cannot be negative") BigDecimal sellingPrice,
            Boolean active
    ) {}

    public record ProductDto(
            Long id,
            String sku,
            String name,
            String category,
            ProductType productType,
            String description,
            String hsnCode,
            BigDecimal gstRate,
            BigDecimal baseSellingPrice,
            String unitCode,
            BigDecimal packWeightGrams,
            int packetsPerCarton,
            BigDecimal reorderLevel,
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
                    p.getProductType(),
                    p.getDescription(),
                    p.getHsnCode(),
                    p.getGstRate(),
                    p.getBaseSellingPrice(),
                    p.getUnitCode(),
                    p.getPackWeightGrams(),
                    p.getPacketsPerCarton(),
                    p.getReorderLevel(),
                    availableStock,
                    p.isActive(),
                    packSizes
            );
        }
    }

    public record CreateProductRequest(
            @NotBlank(message = "Product SKU is required") String sku,
            @NotBlank(message = "Product name is required") String name,
            @NotBlank(message = "Category is required") String category,
            ProductType productType,
            String description,
            @NotBlank(message = "HSN code is required") String hsnCode,
            @NotNull @DecimalMin(value = "0.00", message = "GST rate cannot be negative")
            @DecimalMax(value = "100.00", message = "GST rate cannot exceed 100%") BigDecimal gstRate,
            @NotNull @DecimalMin(value = "0.00", message = "Price cannot be negative") BigDecimal baseSellingPrice,
            @NotBlank(message = "Unit code is required") String unitCode,
            BigDecimal packWeightGrams,
            @Min(1) Integer packetsPerCarton,
            @DecimalMin(value = "0.00", message = "Reorder level cannot be negative") BigDecimal reorderLevel
    ) {
        public CreateProductRequest(
                String sku,
                String name,
                String category,
                String hsnCode,
                BigDecimal gstRate,
                BigDecimal baseSellingPrice,
                String unitCode,
                BigDecimal packWeightGrams,
                Integer packetsPerCarton
        ) {
            this(sku, name, category, ProductType.FINISHED_GOOD, null, hsnCode, gstRate, baseSellingPrice,
                    unitCode, packWeightGrams, packetsPerCarton, new BigDecimal("20.0000"));
        }
    }

    public record UpdateProductRequest(
            @NotBlank(message = "Product name is required") String name,
            @NotBlank(message = "Category is required") String category,
            ProductType productType,
            String description,
            @NotBlank(message = "HSN code is required") String hsnCode,
            @NotNull @DecimalMin(value = "0.00", message = "GST rate cannot be negative")
            @DecimalMax(value = "100.00", message = "GST rate cannot exceed 100%") BigDecimal gstRate,
            @NotNull @DecimalMin(value = "0.00", message = "Price cannot be negative") BigDecimal baseSellingPrice,
            BigDecimal packWeightGrams,
            @Min(1) Integer packetsPerCarton,
            @DecimalMin(value = "0.00", message = "Reorder level cannot be negative") BigDecimal reorderLevel,
            Boolean active
    ) {
        public UpdateProductRequest(
                String name,
                String category,
                String hsnCode,
                BigDecimal gstRate,
                BigDecimal baseSellingPrice,
                BigDecimal packWeightGrams,
                Integer packetsPerCarton,
                Boolean active
        ) {
            this(name, category, null, null, hsnCode, gstRate, baseSellingPrice, packWeightGrams, packetsPerCarton, null, active);
        }
    }

    public record ProductPriceRequest(
            Long packSizeId,
            @NotBlank(message = "Price list name is required") String priceListName,
            @NotNull @DecimalMin(value = "0.00", message = "Price cannot be negative") BigDecimal unitPrice,
            @NotNull(message = "Effective from date is required") LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {
        public ProductPriceRequest(String priceListName, BigDecimal unitPrice, LocalDate effectiveFrom, LocalDate effectiveTo) {
            this(null, priceListName, unitPrice, effectiveFrom, effectiveTo);
        }
    }

    public record ProductPriceDto(
            Long id,
            Long productId,
            Long packSizeId,
            String packLabel,
            String priceListName,
            BigDecimal unitPrice,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active
    ) {
        public static ProductPriceDto from(ProductPrice pp) {
            return new ProductPriceDto(
                    pp.getId(),
                    pp.getProduct().getId(),
                    pp.getPackSize() != null ? pp.getPackSize().getId() : null,
                    pp.getPackSize() != null ? pp.getPackSize().getPackLabel() : null,
                    pp.getPriceListName(),
                    pp.getUnitPrice(),
                    pp.getEffectiveFrom(),
                    pp.getEffectiveTo(),
                    pp.isActive()
            );
        }
    }

    public record UnitDto(String code, String name, String category, String baseUnitCode, BigDecimal conversionToBase) {}
}
