package com.factory.orderaudit.invoice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class InvoiceDtos {

    public record CreateInvoiceRequest(
            @NotNull Long salesOrderId,
            LocalDate invoiceDate,
            LocalDate dueDate
    ) {
        public CreateInvoiceRequest(Long salesOrderId, LocalDate invoiceDate) {
            this(salesOrderId, invoiceDate, null);
        }
    }

    public record GenerateInvoiceDateRequest(
            LocalDate invoiceDate
    ) {}

    public record CreateDispatchRequest(
            LocalDate dispatchDate,
            String vehicleNumber,
            String transporterName,
            String remarks
    ) {}

    public record DispatchItemRequest(
            Long salesOrderItemId,
            Long productId,
            Long packSizeId,
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            String unitCode
    ) {}

    public record CreateDispatchStandaloneRequest(
            Long invoiceId,
            Long salesOrderId,
            LocalDate dispatchDate,
            String vehicleNumber,
            String transporterName,
            String remarks,
            Boolean confirmImmediately,
            @Valid List<DispatchItemRequest> items
    ) {}

    public record CreateCreditNoteRequest(
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank String reason,
            LocalDate creditDate
    ) {}

    public record CreditNoteDto(
            Long id,
            String creditNoteNumber,
            Long invoiceId,
            String invoiceNumber,
            String customerName,
            boolean interState,
            LocalDate creditDate,
            BigDecimal taxableAmount,
            BigDecimal cgstAmount,
            BigDecimal sgstAmount,
            BigDecimal igstAmount,
            BigDecimal amount,
            String reason,
            String createdByUsername,
            OffsetDateTime createdAt
    ) {
        public static CreditNoteDto from(CreditNote cn) {
            return new CreditNoteDto(
                    cn.getId(),
                    cn.getCreditNoteNumber(),
                    cn.getInvoice().getId(),
                    cn.getInvoice().getInvoiceNumber(),
                    cn.getInvoice().getCustomerName() != null
                            ? cn.getInvoice().getCustomerName()
                            : cn.getInvoice().getCustomer().getName(),
                    cn.getInvoice().isInterState(),
                    cn.getCreditDate(),
                    cn.getTaxableAmount(),
                    cn.getCgstAmount(),
                    cn.getSgstAmount(),
                    cn.getIgstAmount(),
                    cn.getAmount(),
                    cn.getReason(),
                    cn.getCreatedBy() != null ? cn.getCreatedBy().getUsername() : null,
                    cn.getCreatedAt()
            );
        }
    }

    public record InvoiceItemDto(
            Long id,
            Long salesOrderItemId,
            Long productId,
            Long packSizeId,
            String packLabel,
            String hsnCode,
            String description,
            BigDecimal quantity,
            String unitCode,
            BigDecimal unitPrice,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgstAmount,
            BigDecimal sgstAmount,
            BigDecimal igstAmount,
            BigDecimal lineTotal
    ) {
        public static InvoiceItemDto from(InvoiceItem ii) {
            return new InvoiceItemDto(
                    ii.getId(),
                    ii.getSalesOrderItemId(),
                    ii.getProduct().getId(),
                    ii.getPackSize() != null ? ii.getPackSize().getId() : null,
                    ii.getPackLabel(),
                    ii.getHsnCode(),
                    ii.getDescription(),
                    ii.getQuantity(),
                    ii.getUnitCode(),
                    ii.getUnitPrice(),
                    ii.getTaxableValue(),
                    ii.getGstRate(),
                    ii.getCgstAmount(),
                    ii.getSgstAmount(),
                    ii.getIgstAmount(),
                    ii.getLineTotal()
            );
        }
    }

    public record DispatchItemDto(
            Long id,
            Long salesOrderItemId,
            Long invoiceItemId,
            Long productId,
            String productSku,
            String productName,
            Long packSizeId,
            String packLabel,
            BigDecimal quantity,
            String unitCode,
            BigDecimal orderedQuantity,
            BigDecimal remainingQuantity,
            Long stockLedgerId
    ) {
        public static DispatchItemDto from(DispatchItem di) {
            return new DispatchItemDto(
                    di.getId(),
                    di.getSalesOrderItem().getId(),
                    di.getInvoiceItem() != null ? di.getInvoiceItem().getId() : null,
                    di.getProduct().getId(),
                    di.getProduct().getSku(),
                    di.getProduct().getName(),
                    di.getPackSize() != null ? di.getPackSize().getId() : null,
                    di.getPackLabel(),
                    di.getQuantity(),
                    di.getUnitCode(),
                    di.getSalesOrderItem().getQuantity(),
                    di.getSalesOrderItem().getRemainingQuantity(),
                    di.getStockLedgerId()
            );
        }
    }

    public record DispatchDto(
            Long id,
            String dispatchNumber,
            DispatchStatus status,
            Long salesOrderId,
            String orderNumber,
            Long invoiceId,
            String invoiceNumber,
            Long customerId,
            String customerName,
            LocalDate dispatchDate,
            String vehicleNumber,
            String transporterName,
            String remarks,
            String dispatchedByName,
            String confirmedByName,
            OffsetDateTime confirmedAt,
            OffsetDateTime createdAt,
            List<DispatchItemDto> items
    ) {
        public static DispatchDto from(Dispatch d) {
            return new DispatchDto(
                    d.getId(),
                    d.getDispatchNumber(),
                    d.getStatus(),
                    d.getSalesOrder().getId(),
                    d.getSalesOrder().getOrderNumber(),
                    d.getInvoice().getId(),
                    d.getInvoice().getInvoiceNumber(),
                    d.getSalesOrder().getCustomer().getId(),
                    d.getSalesOrder().getCustomer().getName(),
                    d.getDispatchDate(),
                    d.getVehicleNumber(),
                    d.getTransporterName(),
                    d.getRemarks(),
                    d.getDispatchedBy() != null ? d.getDispatchedBy().getFullName() : null,
                    d.getConfirmedBy() != null ? d.getConfirmedBy().getFullName() : null,
                    d.getConfirmedAt(),
                    d.getCreatedAt(),
                    d.getItems().stream().map(DispatchItemDto::from).toList()
            );
        }
    }

    public record InvoiceDto(
            Long id,
            String invoiceNumber,
            String financialYear,
            LocalDate invoiceDate,
            LocalDate dueDate,
            Long salesOrderId,
            String orderNumber,
            Long customerId,
            String customerName,
            String customerBillingAddress,
            String customerGstin,
            String sellerName,
            String sellerAddress,
            String sellerGstin,
            String sellerState,
            String placeOfSupply,
            boolean interState,
            BigDecimal taxableTotal,
            BigDecimal cgstTotal,
            BigDecimal sgstTotal,
            BigDecimal igstTotal,
            BigDecimal grandTotal,
            BigDecimal allocatedAmount,
            BigDecimal creditNoteAmount,
            BigDecimal outstandingAmount,
            String termsAndConditions,
            InvoiceStatus status,
            String fulfilmentStatus,
            boolean dispatched,
            DispatchDto dispatch,
            List<DispatchDto> dispatches,
            List<InvoiceItemDto> items
    ) {}
}
