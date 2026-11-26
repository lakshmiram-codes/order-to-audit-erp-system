package com.factory.orderaudit.bom;

import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class BomDtos {

    public record BomItemRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.0001") BigDecimal standardQty,
            @NotBlank String unitCode,
            PackagingRule packagingRule
    ) {}

    public record CreateBomRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin("0.0001") BigDecimal batchSize,
            @NotNull @DecimalMin("0.0001") BigDecimal expectedOutputQty,
            String outputUnitCode,
            LocalDate effectiveDate,
            String notes,
            boolean deactivatePrevious,
            @NotEmpty @Valid List<BomItemRequest> items
    ) {}

    public record BomItemDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            BigDecimal standardQty,
            String unitCode,
            PackagingRule packagingRule
    ) {
        public static BomItemDto from(BomItem bi) {
            return new BomItemDto(
                    bi.getId(),
                    bi.getInventoryItem().getId(),
                    bi.getInventoryItem().getCode(),
                    bi.getInventoryItem().getName(),
                    bi.getItemRole(),
                    bi.getStandardQty(),
                    bi.getUnitCode(),
                    bi.getPackagingRule()
            );
        }
    }

    public record BomDto(
            Long id,
            Long productId,
            String productName,
            String productSku,
            int versionNumber,
            BigDecimal batchSize,
            BigDecimal expectedOutputQty,
            String outputUnitCode,
            LocalDate effectiveDate,
            boolean active,
            String notes,
            List<BomItemDto> items
    ) {
        public static BomDto from(BillOfMaterials b) {
            return new BomDto(
                    b.getId(),
                    b.getProduct().getId(),
                    b.getProduct().getName(),
                    b.getProduct().getSku(),
                    b.getVersionNumber(),
                    b.getBatchSize(),
                    b.getExpectedOutputQty(),
                    b.getOutputUnitCode(),
                    b.getEffectiveDate(),
                    b.isActive(),
                    b.getNotes(),
                    b.getItems().stream().map(BomItemDto::from).toList()
            );
        }
    }
}
