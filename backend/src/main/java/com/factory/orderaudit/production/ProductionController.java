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

import static com.factory.orderaudit.inventory.InventoryDtos.StockLedgerDto;
import static com.factory.orderaudit.production.ProductionDtos.*;

@RestController
@RequestMapping({"/api/production", "/api/production-runs"})
@RequiredArgsConstructor
public class ProductionController {

    private final ProductionService productionService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<ProductionRunDto>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long packSizeId,
            @RequestParam(required = false) Long supervisorId,
            @RequestParam(required = false) ProductionRunStatus status,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(productionService.list(fromDate, toDate, productId, packSizeId, supervisorId, status, search));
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

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> updateDraft(
            @PathVariable Long id,
            @Valid @RequestBody CreateProductionRunRequest request
    ) {
        return ApiResponse.ok("Production draft updated", productionService.updateDraftRun(id, request));
    }

    @GetMapping("/{id}/availability")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<ProductionAvailabilityDto> availability(@PathVariable Long id) {
        return ApiResponse.ok(productionService.checkAvailability(id));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> start(@PathVariable Long id) {
        return ApiResponse.ok("Production started and planned materials issued", productionService.startProduction(id));
    }

    @PutMapping("/{id}/materials/actual")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> recordActualMaterials(
            @PathVariable Long id,
            @Valid @RequestBody RecordActualMaterialsRequest request
    ) {
        return ApiResponse.ok("Actual material consumption recorded", productionService.recordActualMaterials(id, request));
    }

    @PutMapping("/{id}/output")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> recordOutputPhase7(
            @PathVariable Long id,
            @Valid @RequestBody RecordProductionOutputRequest request
    ) {
        return ApiResponse.ok("Production output recorded", productionService.recordOutput(id, request));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> complete(
            @PathVariable Long id,
            @RequestBody(required = false) CompleteProductionRequest request
    ) {
        return ApiResponse.ok("Production run completed and finished goods stocked", productionService.completeProduction(id, request));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<ProductionRunDto> cancel(
            @PathVariable Long id,
            @RequestBody(required = false) CancelProductionRequest request
    ) {
        return ApiResponse.ok("Production run cancelled", productionService.cancelProduction(id, request));
    }

    @GetMapping("/{id}/variance")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<ProductionVarianceDto> variance(@PathVariable Long id) {
        return ApiResponse.ok(productionService.getVariance(id));
    }

    @GetMapping("/{id}/ledger")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<StockLedgerDto>> ledger(@PathVariable Long id) {
        return ApiResponse.ok(productionService.getRunLedger(id));
    }

    // Legacy Phases 1-6 production-run endpoints preserved for existing tests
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
