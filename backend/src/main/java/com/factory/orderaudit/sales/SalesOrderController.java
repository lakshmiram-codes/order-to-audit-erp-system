package com.factory.orderaudit.sales;

import com.factory.orderaudit.common.ApiResponse;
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
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class SalesOrderController {

    private final SalesOrderService salesOrderService;

    @GetMapping
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<SalesOrderDto>> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ApiResponse.ok(salesOrderService.listOrders(status, fromDate, toDate));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<SalesOrderDto> get(@PathVariable Long id) {
        return ApiResponse.ok(salesOrderService.getOrder(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN')")
    public ApiResponse<SalesOrderDto> create(@Valid @RequestBody CreateOrderRequest request) {
        return ApiResponse.ok("Order submitted", salesOrderService.createOrder(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SalesOrderDto> updateBeforeApproval(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderRequest request
    ) {
        return ApiResponse.ok("Order updated", salesOrderService.updateBeforeApproval(id, request));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SalesOrderDto> approve(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean allowShortage
    ) {
        return ApiResponse.ok("Order approved", salesOrderService.approveOrder(id, allowShortage));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SalesOrderDto> reject(
            @PathVariable Long id,
            @Valid @RequestBody RejectOrderRequest request
    ) {
        return ApiResponse.ok("Order rejected", salesOrderService.rejectOrder(id, request));
    }
}
