package com.factory.orderaudit.production;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.production.ProductionDtos.*;

@RestController
@RequestMapping("/api/production-runs")
@RequiredArgsConstructor
public class ProductionController {

    private final ProductionService productionService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<ProductionRunDto>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(productionService.list(fromDate, toDate));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<ProductionRunDto> get(@PathVariable Long id) {
        return ApiResponse.ok(productionService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> create(@Valid @RequestBody CreateProductionRunRequest request) {
        return ApiResponse.ok("Production run created", productionService.createRun(request));
    }

    @PostMapping("/{id}/issue-materials")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> issueMaterials(
            @PathVariable Long id,
            @Valid @RequestBody IssueMaterialsRequest request
    ) {
        return ApiResponse.ok("Materials issued", productionService.issueMaterials(id, request));
    }

    @PostMapping("/{id}/record-output")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> recordOutput(
            @PathVariable Long id,
            @Valid @RequestBody RecordOutputRequest request
    ) {
        return ApiResponse.ok("Production output posted to inventory", productionService.recordOutputAndPost(id, request));
    }

    @PostMapping("/{id}/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> addExpense(
            @PathVariable Long id,
            @Valid @RequestBody AddExpenseRequest request
    ) {
        return ApiResponse.ok("Production expense added", productionService.addExpense(id, request));
    }
}
