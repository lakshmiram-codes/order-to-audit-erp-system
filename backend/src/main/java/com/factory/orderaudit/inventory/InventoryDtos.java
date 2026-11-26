package com.factory.orderaudit.inventory;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public class InventoryDtos {

    public record InventoryItemDto(
            Long id,
            String code,
            String name,
            InventoryItemType itemType,
            String unitCode,
            BigDecimal reorderLevel,
            Long productId,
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
            boolean lowStock
    ) {
        public static StockSummaryDto from(StockBalance sb) {
            InventoryItem item = sb.getInventoryItem();
            boolean low = sb.getQuantityOnHand().compareTo(item.getReorderLevel()) <= 0;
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
                    low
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
            BigDecimal balanceAfter,
            String unitCode,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate transactionDate,
            String createdByUsername,
            String remarks
    ) {
        public static StockLedgerDto from(StockLedger sl) {
            return new StockLedgerDto(
                    sl.getId(),
                    sl.getInventoryItem().getId(),
                    sl.getInventoryItem().getCode(),
                    sl.getInventoryItem().getName(),
                    sl.getInventoryItem().getItemType(),
                    sl.getTransactionType(),
                    sl.getQuantityDelta(),
                    sl.getBalanceAfter(),
                    sl.getUnitCode(),
                    sl.getUnitCost(),
                    sl.getTotalCost(),
                    sl.getSourceDocType(),
                    sl.getSourceDocId(),
                    sl.getSourceDocNumber(),
                    sl.getTransactionDate(),
                    sl.getCreatedBy() != null ? sl.getCreatedBy().getUsername() : "SYSTEM",
                    sl.getRemarks()
            );
        }
    }

    public record CreateAdjustmentRequest(
            @NotNull Long inventoryItemId,
            @NotBlank String adjustmentType, // INCREASE or DECREASE
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            @NotBlank String unitCode,
            @NotBlank String reason,
            LocalDate adjustmentDate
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
