package com.factory.orderaudit.sales;

import com.factory.orderaudit.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.factory.orderaudit.sales.SalesDtos.*;

@RestController
@RequestMapping({"/api/orders", "/api/sales/orders"})
@RequiredArgsConstructor
@Tag(name = "Sales Orders", description = "Phase 8 Sales Order Management, Approval & Stock Availability")
public class SalesOrderController {

    private final SalesOrderService salesOrderService;

    @GetMapping
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    @Operation(summary = "List sales orders (row-scoped for SALESMAN)")
    public ApiResponse<List<SalesOrderDto>> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(salesOrderService.listOrders(status, fromDate, toDate));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    @Operation(summary = "Get sales order details")
    public ApiResponse<SalesOrderDto> get(@PathVariable Long id) {
        return ApiResponse.ok(salesOrderService.getOrder(id));
    }

    @GetMapping("/{id}/availability")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    @Operation(summary = "Check live finished-goods stock availability for a sales order")
    public ApiResponse<OrderAvailabilityDto> availability(@PathVariable Long id) {
        return ApiResponse.ok(salesOrderService.checkAvailability(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    @Operation(summary = "Create a sales order (DRAFT or immediately SUBMITTED)")
    public ApiResponse<SalesOrderDto> create(@Valid @RequestBody CreateOrderRequest req) {
        return ApiResponse.ok("Sales order created", salesOrderService.createOrder(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    @Operation(summary = "Update a DRAFT or SUBMITTED sales order before approval")
    public ApiResponse<SalesOrderDto> updateBeforeApproval(@PathVariable Long id, @Valid @RequestBody UpdateOrderRequest req) {
        return ApiResponse.ok("Sales order updated", salesOrderService.updateBeforeApproval(id, req));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    @Operation(summary = "Submit a DRAFT sales order for ADMIN approval")
    public ApiResponse<SalesOrderDto> submit(@PathVariable Long id) {
        return ApiResponse.ok("Sales order submitted for approval", salesOrderService.submitOrder(id));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Approve a SUBMITTED sales order (with stock revalidation)")
    public ApiResponse<SalesOrderDto> approve(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean allowShortage
    ) {
        return ApiResponse.ok("Sales order approved", salesOrderService.approveOrder(id, allowShortage));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reject a sales order with mandatory reason")
    public ApiResponse<SalesOrderDto> reject(@PathVariable Long id, @Valid @RequestBody RejectOrderRequest req) {
        return ApiResponse.ok("Sales order rejected", salesOrderService.rejectOrder(id, req));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    @Operation(summary = "Cancel a DRAFT, SUBMITTED, or non-invoiced APPROVED sales order")
    public ApiResponse<SalesOrderDto> cancel(
            @PathVariable Long id,
            @RequestBody(required = false) CancelOrderRequest req
    ) {
        return ApiResponse.ok("Sales order cancelled", salesOrderService.cancelOrder(id, req != null ? req.reason() : null));
    }
}
