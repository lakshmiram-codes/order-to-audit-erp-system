package com.factory.orderaudit.invoice;

import com.factory.orderaudit.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "GST Invoices", description = "Phase 8 Financial-Year GST Billing, Immutable Snapshots, PDF & Credit Notes")
public class InvoiceController {

    private final InvoiceService invoiceService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "List GST invoices (row-scoped for SALESMAN)")
    public ApiResponse<List<InvoiceDto>> list(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(invoiceService.list(customerId, fromDate, toDate));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "Get GST invoice details and snapshot items")
    public ApiResponse<InvoiceDto> get(@PathVariable Long id) {
        return ApiResponse.ok(invoiceService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Generate a GST invoice for an APPROVED order")
    public ApiResponse<InvoiceDto> create(@Valid @RequestBody CreateInvoiceRequest req) {
        return ApiResponse.ok("GST invoice generated", invoiceService.createInvoiceForOrder(req));
    }

    @PostMapping("/generate/{orderId}")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Generate a GST invoice for an APPROVED order by path orderId")
    public ApiResponse<InvoiceDto> generateForOrder(
            @PathVariable Long orderId,
            @RequestBody(required = false) GenerateInvoiceDateRequest req
    ) {
        return ApiResponse.ok("GST invoice generated",
                invoiceService.createInvoiceForOrder(new CreateInvoiceRequest(orderId, req != null ? req.invoiceDate() : null)));
    }

    @PostMapping("/{id}/dispatch")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create and confirm full remaining dispatch against an invoice")
    public ApiResponse<DispatchDto> dispatch(
            @PathVariable Long id,
            @RequestBody(required = false) CreateDispatchRequest req
    ) {
        return ApiResponse.ok("Invoice dispatched and finished goods stock deducted",
                invoiceService.dispatchInvoice(id, req));
    }

    @PostMapping("/{id}/credit-note")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Issue a credit note / controlled reversal against a posted invoice")
    public ApiResponse<InvoiceDto> creditNote(@PathVariable Long id, @Valid @RequestBody CreateCreditNoteRequest req) {
        return ApiResponse.ok("Credit note issued", invoiceService.cancelWithCreditNote(id, req));
    }

    @GetMapping("/{id}/credit-notes")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "List credit notes issued for an invoice")
    public ApiResponse<List<CreditNoteDto>> listCreditNotes(@PathVariable Long id) {
        return ApiResponse.ok(invoiceService.listCreditNotes(id));
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "Download or inline-preview the immutable GST invoice PDF")
    public ResponseEntity<byte[]> pdf(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean inline
    ) {
        InvoiceDto inv = invoiceService.get(id);
        byte[] pdfBytes = invoiceService.generatePdf(id);
        String filename = inv.invoiceNumber().replace("/", "-") + ".pdf";
        String disposition = (inline ? "inline" : "attachment") + "; filename=\"" + filename + "\"";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdfBytes.length)
                .body(pdfBytes);
    }
}
