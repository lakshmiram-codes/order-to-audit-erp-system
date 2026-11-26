package com.factory.orderaudit.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class SalesDtos {

    public record OrderItemRequest(
            @NotNull Long productId,
            Long packSizeId,
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            String unitCode,
            BigDecimal unitPriceOverride
    ) {
        public OrderItemRequest(Long productId, BigDecimal quantity, String unitCode, BigDecimal unitPriceOverride) {
            this(productId, null, quantity, unitCode, unitPriceOverride);
        }
    }

    public record CreateOrderRequest(
            @NotNull Long customerId,
            LocalDate orderDate,
            String notes,
            String idempotencyKey,
            @NotEmpty @Valid List<OrderItemRequest> items
    ) {}

    public record UpdateOrderRequest(
            String notes,
            @NotEmpty @Valid List<OrderItemRequest> items
    ) {}

    public record RejectOrderRequest(
            @NotBlank String reason
    ) {}

    public record StockCheckDto(
            Long productId,
            Long packSizeId,
            String productName,
            BigDecimal requestedQty,
            BigDecimal availableQty,
            BigDecimal shortageQty,
            boolean sufficient
    ) {}

    public record SalesOrderItemDto(
            Long id,
            Long productId,
            Long packSizeId,
            String packLabel,
            String productSku,
            String productName,
            String hsnCode,
            BigDecimal gstRate,
            BigDecimal quantity,
            String unitCode,
            BigDecimal unitPrice,
            BigDecimal lineSubtotal
    ) {
        public static SalesOrderItemDto from(SalesOrderItem item) {
            return new SalesOrderItemDto(
                    item.getId(),
                    item.getProduct().getId(),
                    item.getPackSize() != null ? item.getPackSize().getId() : null,
                    item.getPackLabel(),
                    item.getProduct().getSku(),
                    item.getProduct().getName(),
                    item.getProduct().getHsnCode(),
                    item.getProduct().getGstRate(),
                    item.getQuantity(),
                    item.getUnitCode(),
                    item.getUnitPrice(),
                    item.getLineSubtotal()
            );
        }
    }

    public record SalesOrderDto(
            Long id,
            String orderNumber,
            Long customerId,
            String customerName,
            String customerState,
            String customerStateCode,
            String customerGstin,
            Long salesmanId,
            String salesmanName,
            LocalDate orderDate,
            OrderStatus status,
            BigDecimal subtotal,
            BigDecimal estimatedTax,
            BigDecimal estimatedTotal,
            String applicableGstType,
            boolean stockSufficient,
            List<StockCheckDto> stockChecks,
            String rejectionReason,
            String notes,
            OffsetDateTime createdAt,
            List<SalesOrderItemDto> items
    ) {}
}
