package com.factory.orderaudit.invoice;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.invoice.InvoiceDtos.*;

@RestController
@RequestMapping("/api/invoices")
@RequiredArgsConstructor
public class InvoiceController {

    private final InvoiceService invoiceService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    public ApiResponse<List<InvoiceDto>> list(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(invoiceService.list(customerId, fromDate, toDate));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    public ApiResponse<InvoiceDto> get(@PathVariable Long id) {
        return ApiResponse.ok(invoiceService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<InvoiceDto> create(@Valid @RequestBody CreateInvoiceRequest request) {
        return ApiResponse.ok("GST invoice generated", invoiceService.createInvoiceForOrder(request));
    }

    @PostMapping("/{id}/dispatch")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DispatchDto> dispatch(
            @PathVariable Long id,
            @RequestBody(required = false) CreateDispatchRequest request
    ) {
        return ApiResponse.ok("Goods dispatched and finished stock updated", invoiceService.dispatchInvoice(id, request));
    }

    @PostMapping("/{id}/credit-note")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<InvoiceDto> creditNote(
            @PathVariable Long id,
            @Valid @RequestBody CreateCreditNoteRequest request
    ) {
        return ApiResponse.ok("Credit note recorded", invoiceService.cancelWithCreditNote(id, request));
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable Long id) {
        byte[] pdf = invoiceService.generatePdf(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=invoice-" + id + ".pdf")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
