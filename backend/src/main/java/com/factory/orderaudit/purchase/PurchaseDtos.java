package com.factory.orderaudit.purchase;

import com.factory.orderaudit.inventory.InventoryItemType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class PurchaseDtos {

    public record PurchaseItemRequest(
            @NotNull(message = "Inventory item is required") Long inventoryItemId,
            @NotNull(message = "Quantity is required")
            @DecimalMin(value = "0.0001", message = "Quantity must be greater than zero") BigDecimal quantity,
            String unitCode,
            @NotNull(message = "Unit rate is required")
            @DecimalMin(value = "0.00", message = "Purchase rate cannot be negative") BigDecimal unitRate,
            String batchNumber,
            LocalDate expiryDate,
            String remarks
    ) {
        public PurchaseItemRequest(
                Long inventoryItemId,
                BigDecimal quantity,
                String unitCode,
                BigDecimal unitRate,
                String batchNumber,
                LocalDate expiryDate
        ) {
            this(inventoryItemId, quantity, unitCode, unitRate, batchNumber, expiryDate, null);
        }
    }

    public record CreatePurchaseRequest(
            @NotNull(message = "Supplier is required") Long supplierId,
            LocalDate purchaseDate,
            String supplierInvoiceNo,
            LocalDate supplierInvoiceDate,
            @DecimalMin(value = "0.00", message = "Tax amount cannot be negative") BigDecimal taxAmount,
            String notes,
            boolean receiveImmediately,
            @NotEmpty(message = "At least one purchase item is required") @Valid List<PurchaseItemRequest> items
    ) {
        public CreatePurchaseRequest(
                Long supplierId,
                LocalDate purchaseDate,
                String supplierInvoiceNo,
                BigDecimal taxAmount,
                String notes,
                boolean receiveImmediately,
                List<PurchaseItemRequest> items
        ) {
            this(supplierId, purchaseDate, supplierInvoiceNo, null, taxAmount, notes, receiveImmediately, items);
        }
    }

    public record PurchaseActionReasonRequest(
            @NotBlank(message = "Reason is required") String reason
    ) {}

    public record PurchaseItemDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            InventoryItemType itemType,
            BigDecimal quantity,
            String unitCode,
            BigDecimal baseQuantity,
            String baseUnitCode,
            BigDecimal unitRate,
            BigDecimal lineTotal,
            String batchNumber,
            LocalDate expiryDate,
            String remarks
    ) {
        public static PurchaseItemDto from(PurchaseItem pi) {
            return new PurchaseItemDto(
                    pi.getId(),
                    pi.getInventoryItem().getId(),
                    pi.getInventoryItem().getCode(),
                    pi.getInventoryItem().getName(),
                    pi.getInventoryItem().getItemType(),
                    pi.getQuantity(),
                    pi.getUnitCode(),
                    pi.getBaseQuantity() != null ? pi.getBaseQuantity() : pi.getQuantity(),
                    pi.getInventoryItem().getUnitCode(),
                    pi.getUnitRate(),
                    pi.getLineTotal(),
                    pi.getBatchNumber(),
                    pi.getExpiryDate(),
                    pi.getRemarks()
            );
        }
    }

    public record PurchaseDto(
            Long id,
            String purchaseNumber,
            Long supplierId,
            String supplierCode,
            String supplierName,
            LocalDate purchaseDate,
            String supplierInvoiceNo,
            LocalDate supplierInvoiceDate,
            BigDecimal subtotal,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            PurchaseStatus status,
            LocalDate receivedDate,
            OffsetDateTime receivedAt,
            String createdByUsername,
            String receivedByUsername,
            String notes,
            OffsetDateTime createdAt,
            List<PurchaseItemDto> items
    ) {
        public static PurchaseDto from(Purchase p) {
            return new PurchaseDto(
                    p.getId(),
                    p.getPurchaseNumber(),
                    p.getSupplier().getId(),
                    p.getSupplier().getCode(),
                    p.getSupplier().getName(),
                    p.getPurchaseDate(),
                    p.getSupplierInvoiceNo(),
                    p.getSupplierInvoiceDate(),
                    p.getSubtotal(),
                    p.getTaxAmount(),
                    p.getTotalAmount(),
                    p.getStatus(),
                    p.getReceivedDate(),
                    p.getReceivedAt(),
                    p.getCreatedBy() != null ? p.getCreatedBy().getUsername() : "SYSTEM",
                    p.getReceivedBy() != null ? p.getReceivedBy().getUsername() : null,
                    p.getNotes(),
                    p.getCreatedAt(),
                    p.getItems().stream().map(PurchaseItemDto::from).toList()
            );
        }
    }
}
