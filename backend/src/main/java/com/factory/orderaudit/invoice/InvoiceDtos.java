package com.factory.orderaudit.invoice;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class InvoiceDtos {

    public record CreateInvoiceRequest(
            @NotNull Long salesOrderId,
            LocalDate invoiceDate
    ) {}

    public record CreateDispatchRequest(
            LocalDate dispatchDate,
            String vehicleNumber,
            String transporterName,
            String remarks
    ) {}

    public record CreateCreditNoteRequest(
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank String reason,
            LocalDate creditDate
    ) {}

    public record InvoiceItemDto(
            Long id,
            Long productId,
            Long packSizeId,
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
                    ii.getProduct().getId(),
                    ii.getPackSize() != null ? ii.getPackSize().getId() : null,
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

    public record DispatchDto(
            Long id,
            String dispatchNumber,
            LocalDate dispatchDate,
            String vehicleNumber,
            String transporterName,
            String remarks
    ) {
        public static DispatchDto from(Dispatch d) {
            return new DispatchDto(
                    d.getId(),
                    d.getDispatchNumber(),
                    d.getDispatchDate(),
                    d.getVehicleNumber(),
                    d.getTransporterName(),
                    d.getRemarks()
            );
        }
    }

    public record InvoiceDto(
            Long id,
            String invoiceNumber,
            String financialYear,
            LocalDate invoiceDate,
            Long salesOrderId,
            String orderNumber,
            Long customerId,
            String customerName,
            String customerGstin,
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
            InvoiceStatus status,
            boolean dispatched,
            DispatchDto dispatch,
            List<InvoiceItemDto> items
    ) {}
}
