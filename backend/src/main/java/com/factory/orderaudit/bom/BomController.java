package com.factory.orderaudit.bom;

import com.factory.orderaudit.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

import static com.factory.orderaudit.bom.BomDtos.*;

@RestController
@RequestMapping("/api/boms")
@RequiredArgsConstructor
public class BomController {

    private final BomService bomService;
    private final BomCalculationService bomCalculationService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<BomDto>> list(
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) BomStatus status,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(bomService.listAll(productId, status, search));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<BomDto> get(@PathVariable Long id) {
        return ApiResponse.ok(bomService.get(id));
    }

    @GetMapping("/product/{productId}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<BomDto>> byProduct(@PathVariable Long productId) {
        return ApiResponse.ok(bomService.getByProduct(productId));
    }

    @GetMapping("/{id}/versions")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<BomDto>> versions(@PathVariable Long id) {
        return ApiResponse.ok(bomService.getVersionHistory(id));
    }

    @GetMapping("/{id}/compare/{otherId}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<BomVersionComparisonDto> compare(@PathVariable Long id, @PathVariable Long otherId) {
        return ApiResponse.ok(bomService.compareVersions(id, otherId));
    }

    @PostMapping("/{id}/calculate")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<BomCalculationResponse> calculate(
            @PathVariable Long id,
            @Valid @RequestBody BomCalculationRequest request
    ) {
        return ApiResponse.ok(bomCalculationService.calculate(id, request.requestedOutputQty()));
    }

    @GetMapping("/{id}/calculate")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<BomCalculationResponse> calculateGet(
            @PathVariable Long id,
            @RequestParam BigDecimal requestedOutputQty
    ) {
        return ApiResponse.ok(bomCalculationService.calculate(id, requestedOutputQty));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> create(@Valid @RequestBody CreateBomRequest request) {
        return ApiResponse.ok("BOM created", bomService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> updateDraft(@PathVariable Long id, @Valid @RequestBody CreateBomRequest request) {
        return ApiResponse.ok("Draft BOM updated", bomService.updateDraft(id, request));
    }

    @PostMapping("/{id}/create-version")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> createVersion(
            @PathVariable Long id,
            @RequestBody(required = false) CreateBomVersionRequest request
    ) {
        return ApiResponse.ok("New draft BOM version created", bomService.createNewVersion(id, request));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> activate(@PathVariable Long id) {
        return ApiResponse.ok("BOM activated", bomService.activate(id));
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> deactivate(@PathVariable Long id) {
        return ApiResponse.ok("BOM deactivated", bomService.deactivate(id));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')")
    public ApiResponse<BomDto> toggleActive(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("BOM status updated", bomService.setActive(id, active));
    }
}
