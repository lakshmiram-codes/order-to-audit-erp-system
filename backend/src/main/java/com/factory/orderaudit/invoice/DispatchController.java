package com.factory.orderaudit.invoice;

import com.factory.orderaudit.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.factory.orderaudit.invoice.InvoiceDtos.*;

@RestController
@RequestMapping("/api/dispatches")
@RequiredArgsConstructor
@Tag(name = "Dispatches", description = "Phase 8 Dispatch Management & Finished-Goods Stock Deduction")
public class DispatchController {

    private final DispatchService dispatchService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "List dispatches (row-scoped for SALESMAN)")
    public ApiResponse<List<DispatchDto>> list() {
        return ApiResponse.ok(dispatchService.listDispatches());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')")
    @Operation(summary = "Get dispatch details with line items and ledger links")
    public ApiResponse<DispatchDto> get(@PathVariable Long id) {
        return ApiResponse.ok(dispatchService.getDispatch(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a DRAFT dispatch (or immediately confirm when confirmImmediately=true)")
    public ApiResponse<DispatchDto> create(@Valid @RequestBody CreateDispatchStandaloneRequest req) {
        return ApiResponse.ok("Dispatch created", dispatchService.createDispatch(req));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Confirm dispatch and deduct finished-goods inventory transactionally")
    public ApiResponse<DispatchDto> confirm(@PathVariable Long id) {
        return ApiResponse.ok("Dispatch confirmed and stock deducted", dispatchService.confirmDispatch(id));
    }
}
