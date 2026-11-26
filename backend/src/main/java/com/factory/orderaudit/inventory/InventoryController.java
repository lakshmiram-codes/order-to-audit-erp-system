package com.factory.orderaudit.inventory;

import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.common.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.inventory.InventoryDtos.*;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping("/items")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<InventoryItemDto>> listItems(@RequestParam(required = false) InventoryItemType itemType) {
        return ApiResponse.ok(inventoryService.listItems(itemType));
    }

    @GetMapping("/items/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<InventoryItemDetailsDto> getItemDetails(@PathVariable Long id) {
        return ApiResponse.ok(inventoryService.getItemDetails(id));
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<InventoryItemDto> createItem(@Valid @RequestBody CreateInventoryItemRequest request) {
        return ApiResponse.ok("Inventory item created", InventoryItemDto.from(inventoryService.createInventoryItem(request)));
    }

    @PostMapping("/opening-stock")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<StockSummaryDto> recordOpeningStock(@Valid @RequestBody OpeningStockRequest request) {
        return ApiResponse.ok("Opening stock recorded", inventoryService.recordOpeningStock(request));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<StockSummaryDto>> getSummary(
            @RequestParam(required = false) InventoryItemType itemType,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(inventoryService.getStockSummary(itemType, search));
    }

    @GetMapping("/alerts")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<StockSummaryDto>> getLowStockAlerts(
            @RequestParam(required = false) InventoryItemType itemType,
            @RequestParam(defaultValue = "false") boolean outOfStockOnly
    ) {
        return ApiResponse.ok(inventoryService.getLowStockAlerts(itemType, outOfStockOnly));
    }

    @GetMapping("/ledger")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<PageResponse<StockLedgerDto>> getLedger(
            @RequestParam(required = false) Long itemId,
            @RequestParam(required = false) InventoryItemType itemType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return ApiResponse.ok(inventoryService.getLedger(itemId, itemType, fromDate, toDate, page, size));
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> adjustStock(@Valid @RequestBody CreateAdjustmentRequest request) {
        inventoryService.recordAdjustment(request);
        return ApiResponse.ok("Stock adjusted successfully", null);
    }

    @GetMapping("/reconciliation")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')")
    public ApiResponse<List<StockReconciliationDto>> reconcileReport() {
        return ApiResponse.ok(inventoryService.reconcileStock());
    }

    @PostMapping("/reconcile/{itemId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<StockReconciliationDto> reconcileItem(
            @PathVariable Long itemId,
            @RequestParam(required = false) String reason
    ) {
        return ApiResponse.ok("Stock reconciliation processed", inventoryService.reconcileItem(itemId, reason));
    }
}
