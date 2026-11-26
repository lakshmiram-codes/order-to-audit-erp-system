package com.factory.orderaudit.customer;

import com.factory.orderaudit.common.ApiResponse;
import com.factory.orderaudit.pricing.PricingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.factory.orderaudit.customer.CustomerDtos.*;

@RestController
@RequestMapping("/api/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;
    private final PricingService pricingService;

    @GetMapping
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<CustomerDto>> listCustomers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) CustomerType customerType,
            @RequestParam(required = false) Boolean active
    ) {
        return ApiResponse.ok(customerService.listForCurrentUser(search, customerType, active));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<CustomerDto> getCustomer(@PathVariable Long id) {
        return ApiResponse.ok(CustomerDto.from(customerService.getByIdForCurrentUser(id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerDto> createCustomer(@Valid @RequestBody CreateCustomerRequest request) {
        return ApiResponse.ok("Customer created", customerService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerDto> updateCustomer(@PathVariable Long id, @Valid @RequestBody CreateCustomerRequest request) {
        return ApiResponse.ok("Customer updated", customerService.update(id, request));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerDto> updateCustomerStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("Customer status updated", customerService.updateStatus(id, active));
    }

    @GetMapping("/{id}/prices")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<List<CustomerPriceDto>> listCustomerPrices(@PathVariable Long id) {
        return ApiResponse.ok(customerService.listCustomerPrices(id));
    }

    @PostMapping("/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerPriceDto> addCustomPrice(@PathVariable Long id, @Valid @RequestBody CustomerPriceRequest request) {
        return ApiResponse.ok("Customer price added", customerService.addCustomerPrice(id, request));
    }

    @PatchMapping("/prices/{priceId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CustomerPriceDto> toggleCustomPriceStatus(@PathVariable Long priceId, @RequestParam boolean active) {
        return ApiResponse.ok("Customer price status updated", customerService.updateCustomerPriceStatus(priceId, active));
    }

    @GetMapping("/{customerId}/price/{productId}")
    @PreAuthorize("hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')")
    public ApiResponse<Map<String, BigDecimal>> resolvePrice(
            @PathVariable Long customerId,
            @PathVariable Long productId,
            @RequestParam(required = false) Long packSizeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        customerService.getByIdForCurrentUser(customerId);
        BigDecimal price = pricingService.resolveUnitPrice(customerId, productId, packSizeId, date != null ? date : LocalDate.now());
        return ApiResponse.ok(Map.of("unitPrice", price));
    }
}
