package com.factory.orderaudit.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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

    public record ReversePaymentRequest(
            @NotBlank String reason
    ) {}

    public record AllocationDto(
            Long invoiceId,
            String invoiceNumber,
            BigDecimal allocatedAmount,
            boolean reversed,
            OffsetDateTime reversedAt
    ) {}

    public record PaymentDto(
            Long id,
            String paymentNumber,
            Long customerId,
            String customerName,
            LocalDate paymentDate,
            BigDecimal amount,
            BigDecimal unallocatedAmount,
            String paymentMode,
            String referenceNumber,
            String notes,
            PaymentStatus status,
            String reversalReason,
            OffsetDateTime reversedAt,
            String reversedByUsername,
            String recordedByUsername,
            List<AllocationDto> allocations
    ) {
        public static PaymentDto from(Payment p) {
            BigDecimal activeAllocated = p.getStatus() == PaymentStatus.RECORDED
                    ? p.getAllocations().stream()
                    .filter(a -> !a.isReversed())
                    .map(PaymentAllocation::getAllocatedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : BigDecimal.ZERO;
            BigDecimal unalloc = p.getStatus() == PaymentStatus.RECORDED
                    ? p.getAmount().subtract(activeAllocated).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            return new PaymentDto(
                    p.getId(),
                    p.getPaymentNumber(),
                    p.getCustomer().getId(),
                    p.getCustomer().getName(),
                    p.getPaymentDate(),
                    p.getAmount(),
                    unalloc,
                    p.getPaymentMode(),
                    p.getReferenceNumber(),
                    p.getNotes(),
                    p.getStatus(),
                    p.getReversalReason(),
                    p.getReversedAt(),
                    p.getReversedBy() != null ? p.getReversedBy().getUsername() : null,
                    p.getRecordedBy() != null ? p.getRecordedBy().getUsername() : null,
                    p.getAllocations().stream()
                            .map(a -> new AllocationDto(
                                    a.getInvoice().getId(),
                                    a.getInvoice().getInvoiceNumber(),
                                    a.getAllocatedAmount(),
                                    a.isReversed(),
                                    a.getReversedAt()))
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
            BigDecimal totalReceipts,
            BigDecimal unallocatedAdvance,
            BigDecimal totalCreditNotes,
            BigDecimal outstandingBalance,
            BigDecimal netReceivable,
            BigDecimal overdueBalance,
            BigDecimal currentNotDue,
            BigDecimal days1To30,
            BigDecimal days31To60,
            BigDecimal days61To90,
            BigDecimal days90Plus,
            BigDecimal bucket0To30,
            BigDecimal bucket31To60,
            BigDecimal bucket61To90,
            BigDecimal bucket90Plus
    ) {}

    public record InvoiceAgeingDto(
            Long invoiceId,
            String invoiceNumber,
            Long customerId,
            String customerName,
            String customerType,
            LocalDate invoiceDate,
            LocalDate dueDate,
            BigDecimal grandTotal,
            BigDecimal paidAmount,
            BigDecimal creditNoteAmount,
            BigDecimal outstandingAmount,
            long overdueDays,
            String ageingBucket,
            BigDecimal currentNotDue,
            BigDecimal days1To30,
            BigDecimal days31To60,
            BigDecimal days61To90,
            BigDecimal days90Plus,
            String status
    ) {}
}
