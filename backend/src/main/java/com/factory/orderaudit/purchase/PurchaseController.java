package com.factory.orderaudit.purchase;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.purchase.PurchaseDtos.*;

@RestController
@RequestMapping("/api/purchases")
@RequiredArgsConstructor
public class PurchaseController {

    private final PurchaseService purchaseService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<PurchaseDto>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) PurchaseStatus status,
            @RequestParam(required = false) Long supplierId,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(purchaseService.list(fromDate, toDate, status, supplierId, search));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<PurchaseDto> get(@PathVariable Long id) {
        return ApiResponse.ok(purchaseService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PurchaseDto> create(@Valid @RequestBody CreatePurchaseRequest request) {
        return ApiResponse.ok("Purchase recorded", purchaseService.createPurchase(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PurchaseDto> updateDraft(@PathVariable Long id, @Valid @RequestBody CreatePurchaseRequest request) {
        return ApiResponse.ok("Draft purchase updated", purchaseService.updateDraftPurchase(id, request));
    }

    @PostMapping("/{id}/receive")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PurchaseDto> receive(@PathVariable Long id) {
        return ApiResponse.ok("Purchase received into inventory", purchaseService.receivePurchase(id));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PurchaseDto> cancel(@PathVariable Long id, @RequestBody(required = false) PurchaseActionReasonRequest request) {
        return ApiResponse.ok("Purchase cancelled", purchaseService.cancelPurchase(id, request != null ? request.reason() : null));
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PurchaseDto> reverse(@PathVariable Long id, @Valid @RequestBody PurchaseActionReasonRequest request) {
        return ApiResponse.ok("Purchase receipt reversed with audited ledger entry", purchaseService.reversePurchase(id, request.reason()));
    }
}
