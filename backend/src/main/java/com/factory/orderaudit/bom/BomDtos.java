package com.factory.orderaudit.bom;

import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class BomDtos {

    public record BomItemRequest(
            @NotNull(message = "Inventory item is required") Long inventoryItemId,
            @NotNull(message = "Required quantity is required")
            @DecimalMin(value = "0.0001", message = "Required quantity must be greater than zero") BigDecimal standardQty,
            @NotBlank(message = "Unit code is required") String unitCode,
            PackagingRule packagingRule,
            String remarks
    ) {
        public BomItemRequest(Long inventoryItemId, BigDecimal standardQty, String unitCode, PackagingRule packagingRule) {
            this(inventoryItemId, standardQty, unitCode, packagingRule, null);
        }
    }

    public record CreateBomRequest(
            String bomCode,
            @NotNull(message = "Finished product is required") Long productId,
            Long packSizeId,
            @DecimalMin(value = "0.0001", message = "Batch size must be greater than zero") BigDecimal batchSize,
            @NotNull(message = "Expected output quantity is required")
            @DecimalMin(value = "0.0001", message = "Expected output quantity must be greater than zero") BigDecimal expectedOutputQty,
            String outputUnitCode,
            LocalDate effectiveDate,
            LocalDate effectiveUntil,
            String description,
            String notes,
            boolean deactivatePrevious,
            boolean activateImmediately,
            @Valid List<BomItemRequest> items
    ) {
        public CreateBomRequest(
                Long productId,
                BigDecimal batchSize,
                BigDecimal expectedOutputQty,
                String outputUnitCode,
                LocalDate effectiveDate,
                String notes,
                boolean deactivatePrevious,
                List<BomItemRequest> items
        ) {
            this(null, productId, null, batchSize, expectedOutputQty, outputUnitCode,
                    effectiveDate, null, notes, notes, deactivatePrevious, true, items);
        }
    }

    public record CreateBomVersionRequest(
            LocalDate effectiveDate,
            LocalDate effectiveUntil,
            String description,
            String notes
    ) {}

    public record BomCalculationRequest(
            @NotNull(message = "Requested output quantity is required")
            @DecimalMin(value = "0.0001", message = "Requested output quantity must be greater than zero") BigDecimal requestedOutputQty
    ) {}

    public record BomCalculationLineDto(
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            BigDecimal standardQtyPerBom,
            BigDecimal scaledQty,
            String unitCode,
            BigDecimal baseQtyPerBom,
            BigDecimal scaledBaseQty,
            String baseUnitCode,
            PackagingRule packagingRule,
            String remarks
    ) {}

    public record BomCalculationResponse(
            Long bomId,
            String bomCode,
            int versionNumber,
            Long productId,
            String productName,
            Long packSizeId,
            String packLabel,
            BigDecimal bomExpectedOutputQty,
            BigDecimal requestedOutputQty,
            String outputUnitCode,
            BigDecimal scaleFactor,
            boolean readOnlyEstimate,
            List<BomCalculationLineDto> components
    ) {}

    public record BomVersionComparisonItemDto(
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            String changeType,
            BigDecimal fromQty,
            String fromUnitCode,
            BigDecimal toQty,
            String toUnitCode,
            BigDecimal qtyDiff
    ) {}

    public record BomVersionComparisonDto(
            Long fromBomId,
            int fromVersion,
            BomStatus fromStatus,
            Long toBomId,
            int toVersion,
            BomStatus toStatus,
            String bomCode,
            String productName,
            String packLabel,
            BigDecimal fromExpectedOutputQty,
            BigDecimal toExpectedOutputQty,
            List<BomVersionComparisonItemDto> diffs
    ) {}

    public record BomItemDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemRole,
            BigDecimal standardQty,
            String unitCode,
            BigDecimal baseQty,
            String baseUnitCode,
            PackagingRule packagingRule,
            String remarks,
            OffsetDateTime createdAt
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
                    bi.getBaseQty(),
                    bi.getInventoryItem().getUnitCode(),
                    bi.getPackagingRule(),
                    bi.getRemarks(),
                    bi.getCreatedAt()
            );
        }
    }

    public record BomDto(
            Long id,
            String bomCode,
            Long productId,
            String productName,
            String productSku,
            Long packSizeId,
            String packLabel,
            int versionNumber,
            BigDecimal batchSize,
            BigDecimal expectedOutputQty,
            String outputUnitCode,
            BomStatus status,
            LocalDate effectiveDate,
            LocalDate effectiveUntil,
            boolean active,
            String description,
            String notes,
            String createdByUsername,
            OffsetDateTime createdAt,
            String updatedByUsername,
            OffsetDateTime updatedAt,
            List<BomItemDto> items
    ) {
        public static BomDto from(BillOfMaterials b) {
            return new BomDto(
                    b.getId(),
                    b.getBomCode(),
                    b.getProduct().getId(),
                    b.getProduct().getName(),
                    b.getProduct().getSku(),
                    b.getPackSize() != null ? b.getPackSize().getId() : null,
                    b.getPackSize() != null ? b.getPackSize().getPackLabel() : null,
                    b.getVersionNumber(),
                    b.getBatchSize(),
                    b.getExpectedOutputQty(),
                    b.getOutputUnitCode(),
                    b.getStatus(),
                    b.getEffectiveDate(),
                    b.getEffectiveUntil(),
                    b.isActive(),
                    b.getDescription(),
                    b.getNotes(),
                    b.getCreatedBy() != null ? b.getCreatedBy().getUsername() : "SYSTEM",
                    b.getCreatedAt(),
                    b.getUpdatedBy() != null ? b.getUpdatedBy().getUsername() : null,
                    b.getUpdatedAt(),
                    b.getItems().stream().map(BomItemDto::from).toList()
            );
        }
    }
}
