package com.factory.orderaudit.payment;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.payment.PaymentDtos.*;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<PaymentDto>> list(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(paymentService.list(customerId, fromDate, toDate));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PaymentDto> record(@Valid @RequestBody CreatePaymentRequest request) {
        return ApiResponse.ok("Payment recorded and allocated", paymentService.recordPayment(request));
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PaymentDto> reverse(
            @PathVariable Long id,
            @Valid @RequestBody ReversePaymentRequest request
    ) {
        return ApiResponse.ok("Payment reversed safely", paymentService.reversePayment(id, request));
    }

    @GetMapping("/receivables")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<CustomerReceivableDto>> receivables(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOfDate
    ) {
        return ApiResponse.ok(paymentService.getReceivablesAgeing(asOfDate));
    }

    @GetMapping("/receivables/invoices")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<InvoiceAgeingDto>> invoiceReceivables(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOfDate,
            @RequestParam(required = false) Long customerId
    ) {
        return ApiResponse.ok(paymentService.getInvoiceReceivablesAgeing(asOfDate, customerId));
    }
}
