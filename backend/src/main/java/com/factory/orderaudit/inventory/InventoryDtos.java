package com.factory.orderaudit.inventory;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class InventoryDtos {

    public record InventoryItemDto(
            Long id,
            String code,
            String name,
            InventoryItemType itemType,
            String unitCode,
            BigDecimal reorderLevel,
            Long productId,
            Long packSizeId,
            String packLabel,
            boolean active
    ) {
        public static InventoryItemDto from(InventoryItem item) {
            return new InventoryItemDto(
                    item.getId(),
                    item.getCode(),
                    item.getName(),
                    item.getItemType(),
                    item.getUnitCode(),
                    item.getReorderLevel(),
                    item.getProduct() != null ? item.getProduct().getId() : null,
                    item.getPackSize() != null ? item.getPackSize().getId() : null,
                    item.getPackSize() != null ? item.getPackSize().getPackLabel() : null,
                    item.isActive()
            );
        }
    }

    public record CreateInventoryItemRequest(
            @NotBlank String code,
            @NotBlank String name,
            @NotNull InventoryItemType itemType,
            @NotBlank String unitCode,
            @NotNull @DecimalMin("0.00") BigDecimal reorderLevel
    ) {}

    public record StockSummaryDto(
            Long inventoryItemId,
            String code,
            String name,
            InventoryItemType itemType,
            String unitCode,
            BigDecimal quantityOnHand,
            BigDecimal avgUnitCost,
            BigDecimal totalValue,
            BigDecimal reorderLevel,
            boolean lowStock,
            boolean outOfStock,
            boolean active,
            Long productId,
            Long packSizeId,
            String packLabel
    ) {
        public static StockSummaryDto from(StockBalance sb) {
            InventoryItem item = sb.getInventoryItem();
            boolean out = sb.getQuantityOnHand().compareTo(BigDecimal.ZERO) <= 0;
            boolean low = item.isActive()
                    && (item.getProduct() == null || item.getProduct().isActive())
                    && sb.getQuantityOnHand().compareTo(item.getReorderLevel()) <= 0;
            return new StockSummaryDto(
                    item.getId(),
                    item.getCode(),
                    item.getName(),
                    item.getItemType(),
                    item.getUnitCode(),
                    sb.getQuantityOnHand(),
                    sb.getAvgUnitCost(),
                    sb.getTotalValue(),
                    item.getReorderLevel(),
                    low,
                    out,
                    item.isActive(),
                    item.getProduct() != null ? item.getProduct().getId() : null,
                    item.getPackSize() != null ? item.getPackSize().getId() : null,
                    item.getPackSize() != null ? item.getPackSize().getPackLabel() : null
            );
        }
    }

    public record StockLedgerDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemType,
            StockTransactionType transactionType,
            BigDecimal quantityDelta,
            BigDecimal quantityIn,
            BigDecimal quantityOut,
            BigDecimal balanceAfter,
            String unitCode,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate transactionDate,
            OffsetDateTime createdAt,
            String createdByUsername,
            String remarks
    ) {
        public static StockLedgerDto from(StockLedger sl) {
            BigDecimal qtyIn = sl.getQuantityDelta().compareTo(BigDecimal.ZERO) > 0
                    ? sl.getQuantityDelta()
                    : BigDecimal.ZERO;
            BigDecimal qtyOut = sl.getQuantityDelta().compareTo(BigDecimal.ZERO) < 0
                    ? sl.getQuantityDelta().abs()
                    : BigDecimal.ZERO;
            return new StockLedgerDto(
                    sl.getId(),
                    sl.getInventoryItem().getId(),
                    sl.getInventoryItem().getCode(),
                    sl.getInventoryItem().getName(),
                    sl.getInventoryItem().getItemType(),
                    sl.getTransactionType(),
                    sl.getQuantityDelta(),
                    qtyIn,
                    qtyOut,
                    sl.getBalanceAfter(),
                    sl.getUnitCode(),
                    sl.getUnitCost(),
                    sl.getTotalCost(),
                    sl.getSourceDocType(),
                    sl.getSourceDocId(),
                    sl.getSourceDocNumber(),
                    sl.getTransactionDate(),
                    sl.getCreatedAt(),
                    sl.getCreatedBy() != null ? sl.getCreatedBy().getUsername() : "SYSTEM",
                    sl.getRemarks()
            );
        }
    }

    public record InventoryItemDetailsDto(
            StockSummaryDto item,
            List<StockLedgerDto> recentMovements
    ) {}

    public record CreateAdjustmentRequest(
            @NotNull Long inventoryItemId,
            @NotBlank String adjustmentType, // INCREASE or DECREASE
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            @NotBlank String unitCode,
            @NotBlank String reason,
            LocalDate adjustmentDate,
            String reasonCode,
            String remarks
    ) {
        public CreateAdjustmentRequest(
                Long inventoryItemId,
                String adjustmentType,
                BigDecimal quantity,
                String unitCode,
                String reason,
                LocalDate adjustmentDate
        ) {
            this(inventoryItemId, adjustmentType, quantity, unitCode, reason, adjustmentDate, "OTHER", null);
        }
    }

    public record OpeningStockRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.0000") BigDecimal quantity,
            String unitCode,
            @NotNull @DecimalMin("0.00") BigDecimal unitCost,
            LocalDate asOfDate,
            String remarks
    ) {}

    public record StockConsumptionResult(
            BigDecimal quantityConsumed,
            BigDecimal unitCost,
            BigDecimal totalCost
    ) {}

    public record StockReconciliationDto(
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemType,
            String unitCode,
            BigDecimal balanceQty,
            BigDecimal ledgerQty,
            BigDecimal qtyDiscrepancy,
            BigDecimal balanceValue,
            BigDecimal ledgerValue,
            BigDecimal valueDiscrepancy,
            boolean reconciled
    ) {}
}
