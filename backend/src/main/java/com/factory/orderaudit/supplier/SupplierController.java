package com.factory.orderaudit.supplier;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.factory.orderaudit.supplier.SupplierDtos.*;

@RestController
@RequestMapping("/api/suppliers")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService supplierService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<SupplierDto>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean active
    ) {
        return ApiResponse.ok(supplierService.list(search, category, active));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SupplierDto> create(@Valid @RequestBody CreateSupplierRequest req) {
        return ApiResponse.ok("Supplier created", supplierService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SupplierDto> update(@PathVariable Long id, @Valid @RequestBody CreateSupplierRequest req) {
        return ApiResponse.ok("Supplier updated", supplierService.update(id, req));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SupplierDto> updateStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("Supplier status updated", supplierService.updateStatus(id, active));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<SupplierDto> get(@PathVariable Long id) {
        return ApiResponse.ok(supplierService.get(id));
    }
}
