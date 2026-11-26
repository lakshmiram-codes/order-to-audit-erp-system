package com.factory.orderaudit.purchase;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class PurchaseDtos {

    public record PurchaseItemRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            String unitCode,
            @NotNull @DecimalMin("0.01") BigDecimal unitRate,
            String batchNumber,
            LocalDate expiryDate
    ) {}

    public record CreatePurchaseRequest(
            @NotNull Long supplierId,
            LocalDate purchaseDate,
            String supplierInvoiceNo,
            @DecimalMin("0.00") BigDecimal taxAmount,
            String notes,
            boolean receiveImmediately,
            @NotEmpty @Valid List<PurchaseItemRequest> items
    ) {}

    public record PurchaseItemDto(
            Long id,
            Long inventoryItemId,
            String itemCode,
            String itemName,
            BigDecimal quantity,
            String unitCode,
            BigDecimal unitRate,
            BigDecimal lineTotal,
            String batchNumber,
            LocalDate expiryDate
    ) {
        public static PurchaseItemDto from(PurchaseItem pi) {
            return new PurchaseItemDto(
                    pi.getId(),
                    pi.getInventoryItem().getId(),
                    pi.getInventoryItem().getCode(),
                    pi.getInventoryItem().getName(),
                    pi.getQuantity(),
                    pi.getUnitCode(),
                    pi.getUnitRate(),
                    pi.getLineTotal(),
                    pi.getBatchNumber(),
                    pi.getExpiryDate()
            );
        }
    }

    public record PurchaseDto(
            Long id,
            String purchaseNumber,
            Long supplierId,
            String supplierName,
            LocalDate purchaseDate,
            String supplierInvoiceNo,
            BigDecimal subtotal,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            PurchaseStatus status,
            OffsetDateTime receivedAt,
            String notes,
            List<PurchaseItemDto> items
    ) {
        public static PurchaseDto from(Purchase p) {
            return new PurchaseDto(
                    p.getId(),
                    p.getPurchaseNumber(),
                    p.getSupplier().getId(),
                    p.getSupplier().getName(),
                    p.getPurchaseDate(),
                    p.getSupplierInvoiceNo(),
                    p.getSubtotal(),
                    p.getTaxAmount(),
                    p.getTotalAmount(),
                    p.getStatus(),
                    p.getReceivedAt(),
                    p.getNotes(),
                    p.getItems().stream().map(PurchaseItemDto::from).toList()
            );
        }
    }
}
