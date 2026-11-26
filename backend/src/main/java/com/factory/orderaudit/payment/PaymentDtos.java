package com.factory.orderaudit.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class PaymentDtos {

    public record AllocationRequest(
            @NotNull Long invoiceId,
            @NotNull @DecimalMin("0.01") BigDecimal amount
    ) {}

    public record CreatePaymentRequest(
            @NotNull Long customerId,
            LocalDate paymentDate,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank String paymentMode,
            String referenceNumber,
            String notes,
            @Valid List<AllocationRequest> allocations
    ) {}

    public record AllocationDto(
            Long invoiceId,
            String invoiceNumber,
            BigDecimal allocatedAmount
    ) {}

    public record PaymentDto(
            Long id,
            String paymentNumber,
            Long customerId,
            String customerName,
            LocalDate paymentDate,
            BigDecimal amount,
            String paymentMode,
            String referenceNumber,
            String notes,
            List<AllocationDto> allocations
    ) {
        public static PaymentDto from(Payment p) {
            return new PaymentDto(
                    p.getId(),
                    p.getPaymentNumber(),
                    p.getCustomer().getId(),
                    p.getCustomer().getName(),
                    p.getPaymentDate(),
                    p.getAmount(),
                    p.getPaymentMode(),
                    p.getReferenceNumber(),
                    p.getNotes(),
                    p.getAllocations().stream()
                            .map(a -> new AllocationDto(
                                    a.getInvoice().getId(),
                                    a.getInvoice().getInvoiceNumber(),
                                    a.getAllocatedAmount()))
                            .toList()
            );
        }
    }

    public record CustomerReceivableDto(
            Long customerId,
            String customerName,
            String customerType,
            BigDecimal totalInvoiced,
            BigDecimal totalPaid,
            BigDecimal totalCreditNotes,
            BigDecimal outstandingBalance,
            BigDecimal bucket0To30,
            BigDecimal bucket31To60,
            BigDecimal bucket61To90,
            BigDecimal bucket90Plus
    ) {}
}
