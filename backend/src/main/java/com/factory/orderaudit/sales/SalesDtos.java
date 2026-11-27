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
            LocalDate requestedDeliveryDate,
            String notes,
            String idempotencyKey,
            Boolean submitImmediately,
            @NotEmpty @Valid List<OrderItemRequest> items
    ) {
        public CreateOrderRequest(
                Long customerId,
                LocalDate orderDate,
                String notes,
                String idempotencyKey,
                List<OrderItemRequest> items
        ) {
            this(customerId, orderDate, null, notes, idempotencyKey, true, items);
        }
    }

    public record UpdateOrderRequest(
            String notes,
            LocalDate requestedDeliveryDate,
            @NotEmpty @Valid List<OrderItemRequest> items
    ) {
        public UpdateOrderRequest(String notes, List<OrderItemRequest> items) {
            this(notes, null, items);
        }
    }

    public record RejectOrderRequest(
            @NotBlank String reason
    ) {}

    public record CancelOrderRequest(
            String reason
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

    public record OrderAvailabilityDto(
            Long orderId,
            String orderNumber,
            OrderStatus status,
            boolean allSufficient,
            List<StockCheckDto> items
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
            BigDecimal dispatchedQuantity,
            BigDecimal remainingQuantity,
            String unitCode,
            BigDecimal unitPrice,
            BigDecimal discountAmount,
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
                    item.getGstRate() != null ? item.getGstRate() : item.getProduct().getGstRate(),
                    item.getQuantity(),
                    item.getDispatchedQuantity(),
                    item.getRemainingQuantity(),
                    item.getUnitCode(),
                    item.getUnitPrice(),
                    item.getDiscountAmount(),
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
            LocalDate requestedDeliveryDate,
            OrderStatus status,
            BigDecimal subtotal,
            BigDecimal estimatedTax,
            BigDecimal estimatedTotal,
            String applicableGstType,
            boolean stockSufficient,
            List<StockCheckDto> stockChecks,
            String rejectionReason,
            String notes,
            String approvedByName,
            OffsetDateTime approvedAt,
            OffsetDateTime submittedAt,
            OffsetDateTime rejectedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            List<SalesOrderItemDto> items
    ) {}
}
